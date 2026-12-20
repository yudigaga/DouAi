package com.douai.module.feature;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;
import com.douai.module.diagnostics.DouAiLog;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** In-process user download tasks; URLs and credentials never enter public snapshots. */
public final class DownloadTasks {
    interface Work { String run(DownloadTransfer transfer) throws Exception; }
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ThreadPoolExecutor WORKERS = new ThreadPoolExecutor(2, 2, 30,
            TimeUnit.SECONDS, new ArrayBlockingQueue<>(16));
    private static final BoundedMediaQueue QUEUE = new BoundedMediaQueue(WORKERS);
    private static final ThreadPoolExecutor CANCELLATIONS = new ThreadPoolExecutor(2, 2, 30,
            TimeUnit.SECONDS, new ArrayBlockingQueue<>(16), task -> {
        Thread thread = new Thread(task, "DouAi-download-cancel"); thread.setDaemon(true); return thread;
    });
    private static final ScheduledThreadPoolExecutor CLOCK = new ScheduledThreadPoolExecutor(1, task -> {
        Thread thread = new Thread(task, "DouAi-download-clock"); thread.setDaemon(true); return thread;
    });
    private static final Map<String, Task> TASKS = new LinkedHashMap<>();
    private static final CopyOnWriteArrayList<Runnable> LISTENERS = new CopyOnWriteArrayList<>();
    private static final AtomicBoolean NOTIFY_PENDING = new AtomicBoolean();
    static Supplier<DownloadTransfer> transfers = DownloadTransfer::new;
    static {
        CLOCK.setRemoveOnCancelPolicy(true);
        WORKERS.allowCoreThreadTimeOut(true);
        CANCELLATIONS.allowCoreThreadTimeOut(true);
    }
    private DownloadTasks() { }

    public static final class Snapshot {
        public final String id, name, phase, status;
        public final long bytes, totalBytes;
        public final int completedFiles, totalFiles;
        public final boolean cancellable, retryable;
        public Snapshot(String id, String name, String phase, String status, long bytes, long totalBytes,
                        int completedFiles, int totalFiles, boolean cancellable) {
            this(id, name, phase, status, bytes, totalBytes, completedFiles, totalFiles, cancellable, false);
        }
        Snapshot(String id, String name, String phase, String status, long bytes, long totalBytes,
                 int completedFiles, int totalFiles, boolean cancellable, boolean retryable) {
            this.id = id; this.name = name; this.phase = phase; this.status = status;
            this.bytes = bytes; this.totalBytes = totalBytes; this.completedFiles = completedFiles;
            this.totalFiles = totalFiles; this.cancellable = cancellable; this.retryable = retryable;
        }
    }

    public static List<Snapshot> snapshots() {
        List<Snapshot> result = new ArrayList<>();
        synchronized (TASKS) { for (Task task : TASKS.values()) result.add(task.snapshot()); }
        Collections.reverse(result);
        return Collections.unmodifiableList(result);
    }
    public static AutoCloseable listen(Runnable listener) {
        LISTENERS.add(listener);
        return () -> LISTENERS.remove(listener);
    }
    public static void cancel(String id) {
        Task task;
        synchronized (TASKS) { task = TASKS.get(id); }
        if (task != null) task.cancel();
    }
    public static void retry(String id) {
        Task task;
        synchronized (TASKS) { task = TASKS.get(id); }
        if (task == null) return;
        Work work;
        String key;
        synchronized (task) {
            work = task.retryWork;
            if (!task.terminal || work == null) return;
            key = task.retryKey;
            task.retryWork = null;
        }
        changed();
        Task retried = submit(task.context, key, task.label, work, task.log, null, 0, work);
        if (retried == null) {
            synchronized (task) { if (key.equals(task.retryKey)) task.retryWork = work; }
            changed();
        }
    }
    static Task submit(Context source, String key, String name, Work work, Consumer<String> log) {
        return submit(source,key,name,work,log,null,0);
    }
    static Task submit(Context source, String key, String name, Work work, Consumer<String> log,
            com.douai.module.analytics.LocalAnalytics.FlowOperation flow, int taskIndex) {
        return submit(source, key, name, work, log, flow, taskIndex, false);
    }
    static Task submit(Context source, String key, String name, Work work, Consumer<String> log,
            com.douai.module.analytics.LocalAnalytics.FlowOperation flow, int taskIndex, boolean canRetry) {
        return submit(source, key, name, work, log, flow, taskIndex, canRetry ? work : null);
    }

    static Task submit(Context source, String key, String name, Work work, Consumer<String> log,
            com.douai.module.analytics.LocalAnalytics.FlowOperation flow, int taskIndex, Work retry) {
        Context application = source.getApplicationContext();
        Task task = new Task(application == null ? source : application, key, name, log,
                key.startsWith("third-party\n") ? "第三方下载失败，请重试" : "媒体保存失败，请重试");
        if (retry != null) task.retryKey = key;
        synchronized (TASKS) { TASKS.put(task.id, task); }
        task.transfer.analytics = flow; task.transfer.analyticsTask = taskIndex;
        task.operation.stage("queue_requested", "business_result=pending");
        BoundedMediaQueue.Rejection[] rejection = new BoundedMediaQueue.Rejection[1];
        BoundedMediaQueue.Handle handle = QUEUE.submit(key, task.operation.wrap(() -> task.run(work, retry)),
                task.operation.wrap(task::released), reason -> rejection[0] = reason);
        if (handle == null) {
            boolean duplicate = rejection[0] == BoundedMediaQueue.Rejection.DUPLICATE;
            String reason = duplicate ? "duplicate" : "queue_full";
            task.operation.finish(DouAiLog.Outcome.SKIPPED, reason, "queue_did_not_accept");
            if (retry == null) {
                synchronized (TASKS) { TASKS.remove(task.id); }
            } else {
                String message = duplicate ? "素材已在下载队列中" : "下载队列已满，请稍后再试";
                synchronized (task) {
                    task.status = "not_queued";
                    task.transfer.phase = message;
                    task.retryKey = null;
                    task.terminal = true;
                }
                trim();
                changed();
                MAIN.post(() -> Toast.makeText(task.context, message, Toast.LENGTH_SHORT).show());
            }
            return null;
        }
        synchronized (TASKS) {
            if (TASKS.containsKey(task.id)) for (Task older : TASKS.values()) {
                if (older == task) break;
                synchronized (older) {
                    if (older.terminal && key.equals(older.retryKey)) {
                        older.retryKey = null;
                        older.retryWork = null;
                    }
                }
            }
        }
        if (flow != null) flow.stage("accepted", taskIndex);
        synchronized (task) { if (!task.terminal) task.handle = handle; }
        if (task.transfer.isCancelled()) handle.cancel();
        changed();
        return task;
    }
    private static void changed() {
        if (!NOTIFY_PENDING.compareAndSet(false, true)) return;
        MAIN.post(() -> {
            NOTIFY_PENDING.set(false);
            for (Runnable listener : LISTENERS) try { listener.run(); } catch (RuntimeException ignored) { }
        });
    }
    private static void trim() {
        synchronized (TASKS) {
            int finished = 0;
            for (Task task : TASKS.values()) if (task.terminal) finished++;
            java.util.Iterator<Task> iterator = TASKS.values().iterator();
            while (finished > 50 && iterator.hasNext()) if (iterator.next().terminal) {
                iterator.remove(); finished--;
            }
        }
    }

    static final class Task {
        final String id = UUID.randomUUID().toString();
        final Context context;
        final String label;
        final Consumer<String> log;
        final String failureMessage;
        private final AnalyticsActionCapture analytics;
        final DouAiLog.Operation operation;
        final boolean parser;
        final DownloadTransfer transfer = transfers.get();
        volatile BoundedMediaQueue.Handle handle;
        volatile String status = "queued";
        volatile String result = "failed";
        volatile String successMessage = "下载已完成";
        volatile boolean terminal;
        volatile Work retryWork;
        String retryKey;
        DownloadFailure failureReason = DownloadFailure.UNKNOWN;
        final AtomicBoolean disconnectQueued = new AtomicBoolean();
        Task(Context context, String key, String name, Consumer<String> log, String failureMessage) {
            this.context = context; this.label = name; this.log = log; this.failureMessage = failureMessage;
            parser = key.startsWith("third-party\nparse\n");
            String feature = parser ? "third_party_parse" : key.startsWith("third-party\n")
                    ? "third_party_download" : key.startsWith("official-live-photo\n") ? "live_photo_download" : "media_download";
            operation = DouAiLog.begin(feature, "user_download");
            transfer.operation = operation;
            operation.stage("ready", "task_ref=" + DouAiLog.reference(id) + "; source_ref=" + DouAiLog.reference(key));
            // A parser finishing is not saved media. Completed saves count once per task, with no
            // work/visit attribution: a later foreground card must never inherit this completion.
            analytics = parser ? null : AnalyticsActionCapture.capture(context, null);
            transfer.name = name; transfer.changed = DownloadTasks::changed;
        }
        Snapshot snapshot() {
            return new Snapshot(id, transfer.name, transfer.phase, status, transfer.bytes, transfer.totalBytes,
                    transfer.completedFiles, transfer.totalFiles, !terminal && !"cancelling".equals(status),
                    terminal && retryWork != null);
        }
        void run(Work work) { run(work, null); }

        void run(Work work, Work retry) {
            java.util.concurrent.ScheduledFuture<?> watchdog = null;
            try {
                operation.stage("queue_admitted", "accepted=true; business_result=pending");
                transfer.start();
                synchronized (this) {
                    transfer.check();
                    status = "running";
                }
                transfer.phase("准备下载");
                watchdog = CLOCK.scheduleWithFixedDelay(this::watch, 1, 1, TimeUnit.SECONDS);
                successMessage = work.run(transfer);
                operation.stage("work_returned", "completedFiles=" + transfer.completedFiles + "; totalFiles=" + transfer.totalFiles
                        + "; saveEvidence=" + transfer.savedEvidenceCount);
                transfer.complete();
                result = "completed";
            } catch (Exception failure) {
                failureReason = transfer.cleanupUnconfirmed ? DownloadFailure.RESIDUE : DownloadFailure.classify(failure);
                transfer.transportTimedOut |= failureReason == DownloadFailure.TIMEOUT;
                result = transfer.isTimedOut() ? "timed_out" : transfer.isCancelled()
                        || failure instanceof java.util.concurrent.CancellationException ? "cancelled" : "failed";
                if ("failed".equals(result) && failureReason.retryable && transfer.savedEvidenceCount == 0) {
                    retryWork = retry;
                }
                operation.error("download_work", failure);
                if ("failed".equals(result) && log != null) try {
                    log.accept("Download failed: " + failure.getClass().getSimpleName());
                } catch (RuntimeException ignored) { }
            } finally {
                if (watchdog != null) watchdog.cancel(false);
                transfer.onStop(null);
            }
        }
        void watch() {
            try { transfer.check(); }
            catch (Exception stopped) {
                synchronized (this) { if (terminal) return; status = "cancelling"; }
                stopInBackground();
                changed();
            }
        }
        void cancel() {
            synchronized (this) {
                if (terminal || !transfer.requestCancel(false)) return;
                status = "cancelling";
            }
            operation.stage("cancel_requested", "origin=user; resources_closed_asynchronously=true");
            changed();
            stopInBackground();
        }
        private void stopInBackground() {
            BoundedMediaQueue.Handle active = handle;
            if (active != null) active.cancel();
            if (!transfer.hasResources() || !disconnectQueued.compareAndSet(false, true)) return;
            try {
                CANCELLATIONS.execute(() -> {
                    try { transfer.disconnect(); }
                    finally { disconnectQueued.set(false); }
                });
            } catch (java.util.concurrent.RejectedExecutionException busy) {
                // The running task's existing watchdog retries; never block the caller or add threads.
                disconnectQueued.set(false);
            }
        }
        void released() {
            synchronized (this) {
                if (terminal) { operation.stage("duplicate_release", "ignored=true"); return; }
                status = transfer.isTimedOut() ? "timed_out" : transfer.isCancelled() ? "cancelled" : result;
                if (!"failed".equals(status)) retryWork = null;
                if (retryWork == null) retryKey = null;
                handle = null;
                transfer.phase = failureReason == DownloadFailure.RESIDUE ? failureReason.message
                        : "completed".equals(status) ? "已完成" : "cancelled".equals(status) ? "已取消"
                        : "timed_out".equals(status) ? "超过 30 分钟，已停止"
                        : failureReason == DownloadFailure.UNKNOWN ? failureReason.message + "（编号 " + DouAiLog.reference(id) + "）"
                        : failureReason.message;
                terminal = true;
            }
            DouAiLog.Outcome outcome = "timed_out".equals(status) || "failed".equals(status) && transfer.transportTimedOut ? DouAiLog.Outcome.TIMED_OUT
                    : "cancelled".equals(status) ? DouAiLog.Outcome.CANCELLED
                    : !"completed".equals(status) ? DouAiLog.Outcome.FAILED
                    : parser || transfer.savedEvidenceCount > 0 ? DouAiLog.Outcome.SUCCESS : DouAiLog.Outcome.UNCONFIRMED;
            operation.finish(outcome, parser && "completed".equals(status) ? "parser_returned_plan"
                    : "completed".equals(status) && transfer.savedEvidenceCount == 0 ? "save_evidence_missing"
                    : transfer.transportTimedOut ? "transport_timeout" : status,
                    "completedFiles=" + transfer.completedFiles + "; totalFiles=" + transfer.totalFiles
                            + "; saveEvidence=" + transfer.savedEvidenceCount + "; bytes=" + transfer.bytes);
            if (transfer.analytics != null) transfer.analytics.stage("completed".equals(status) ? "task_end" : "cancelled".equals(status) ? "cancelled" : "failure", transfer.analyticsTask);
            if ("completed".equals(status) && analytics != null) {
                analytics.manual("download_completed", "下载任务完成", "confirmed");
            }
            trim(); changed();
            MAIN.post(() -> {
                try { Toast.makeText(context, "completed".equals(status) ? successMessage
                        : "failed".equals(status) && failureReason == DownloadFailure.UNKNOWN ? failureMessage
                        : transfer.phase, Toast.LENGTH_SHORT).show(); }
                catch (RuntimeException ignored) { }
            });
        }
    }
}
