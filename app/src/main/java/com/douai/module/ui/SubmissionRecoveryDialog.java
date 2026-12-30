package com.douai.module.ui;

import com.douai.module.diagnostics.DouAiLog;

import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import com.douai.module.config.AutomationHistoryStore;
import com.douai.module.config.SubmissionLedger;
import com.douai.module.feature.CommentReplyLedger;
import com.douai.module.feature.FollowListSnapshot;
import com.douai.module.feature.NativeFollowLists;
import com.douai.module.ui.miuix.MiuixDialogBuilder;
import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.function.Supplier;

/** Account-scoped human reconciliation; opening this page never sends or retries anything. */
final class SubmissionRecoveryDialog implements AutoCloseable {
    private enum Channel {
        ALL("全部"), PRIVATE("私聊"), GROUP("群聊"), COMMENT("评论回复"), DANMAKU("弹幕回复"),
        UNKNOWN("私信（类型未记录）"), AUTO_COMMENT("自动评论");

        final String label;
        Channel(String label) { this.label = label; }
    }

    private record Status(Channel channel, String label, SubmissionLedger.Entry message, CommentReplyLedger.Submission notice) {
        long timestamp() { return notice == null ? message.timestamp : notice.timestamp; }
        boolean recoverable() { return notice == null ? message.recoverable : notice.recoverable; }
        String status() { return notice == null ? message.status : notice.status; }
        String identity() { return notice == null ? message.identity : notice.incomingId; }
    }

    private record Page(List<Status> entries, String health) {}
    private final Context context;
    private final boolean miuix;
    private final String kind;
    private final SubmissionLedger ledger;
    private final ExecutorService worker;
    private final Supplier<String> account;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final TextView summary;
    private final Rows rows = new Rows();
    private final ListView list;
    private final Map<Channel, TextView> tabs = new HashMap<>();
    private Channel filter = Channel.ALL;
    private Page page;
    private final AlertDialog dialog;
    private AutoCloseable accountListener;
    private AlertDialog confirmation;
    private Future<?> work;
    private volatile int generation;
    private volatile boolean closed;
    private String loadedAccount = "";
    private long loadedEpoch;

    SubmissionRecoveryDialog(Context context, String kind, boolean miuix, ExecutorService worker) {
        this(context, kind, miuix, worker, NativeFollowLists::currentAccountUid);
    }

    SubmissionRecoveryDialog(Context context, String kind, boolean miuix, ExecutorService worker, Supplier<String> account) {
        if (!AutomationHistoryStore.COMMENT.equals(kind) && !AutomationHistoryStore.REPLY.equals(kind))
            throw new IllegalArgumentException("Unsupported submission kind");
        this.context = context; this.kind = kind; this.miuix = miuix; this.worker = worker; this.account = account;
        ledger = new SubmissionLedger(context.getSharedPreferences(AutomationHistoryStore.COMMENT.equals(kind)
                ? SubmissionLedger.COMMENT_FILE : SubmissionLedger.REPLY_FILE, Context.MODE_PRIVATE), SubmissionLedger.DEFAULT_CAPACITY);
        LinearLayout content = new LinearLayout(context); content.setOrientation(LinearLayout.VERTICAL);
        if (AutomationHistoryStore.REPLY.equals(kind)) content.addView(filters());
        summary = label("正在读取发送状态…"); summary.setTag("submission.summary"); content.addView(summary);
        list = new ListView(context); list.setTag("submission.records"); list.setAdapter(rows);
        content.addView(list, new LinearLayout.LayoutParams(-1, dp(330)));
        dialog = new MiuixDialogBuilder(context, miuix)
                .setTitle(AutomationHistoryStore.COMMENT.equals(kind) ? "自动评论发送状态" : "回复发送状态")
                .setView(content).setNegativeButton("关闭", null).setNeutralButton("刷新", null).create();
        dialog.setOnShowListener(ignored -> {
            accountListener = NativeFollowLists.listen(() -> main.post(this::checkAccount));
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(view -> refresh("")); refresh("");
        });
        dialog.setOnDismissListener(ignored -> close());
    }

    AlertDialog dialog() { return dialog; }

    private View filters() {
        HorizontalScrollView scroll = new HorizontalScrollView(context);
        scroll.setHorizontalScrollBarEnabled(false);
        LinearLayout bar = new LinearLayout(context);
        bar.setPadding(dp(10), dp(4), dp(10), dp(4));
        for (Channel channel : List.of(Channel.ALL, Channel.PRIVATE, Channel.GROUP, Channel.COMMENT, Channel.DANMAKU)) {
            TextView tab = label(channel.label);
            tab.setTag("submission.filter." + channel.name());
            tab.setPadding(dp(12), dp(10), dp(12), dp(10));
            tab.setOnClickListener(v -> {
                checkAccount();
                filter = channel;
                render("");
            });
            tabs.put(channel, tab);
            bar.addView(tab);
        }
        scroll.addView(bar);
        return scroll;
    }

    private void checkAccount() {
        if (closed || loadedAccount.isEmpty() || sameAccount(loadedAccount, loadedEpoch)) return;
        generation++;
        clearPage();
        summary.setText("账号已切换，请刷新。");
    }

    private boolean sameAccount(String uid, long epoch) {
        return !closed && uid.equals(currentAccount()) && epoch == FollowListSnapshot.current().accountEpoch;
    }

    private void clearPage() {
        if (confirmation != null) { confirmation.dismiss(); confirmation = null; }
        loadedAccount = "";
        page = null;
        rows.setEntries(Collections.emptyList());
    }

    private void refresh(String outcome) {
        if (closed) return;
        int ticket = ++generation;
        // Invalidating the ticket stops queued decisions. Interrupting a commit can poison the live ledger.
        if (work != null) work.cancel(false);
        clearPage();
        summary.setText(outcome.isEmpty() ? "正在读取发送状态…" : outcome);
        work = worker.submit(() -> {
            String uid = currentAccount();
            long epoch = FollowListSnapshot.current().accountEpoch;
            if (!uid.matches("[1-9][0-9]{0,19}")) {
                main.post(() -> { if (current(ticket)) summary.setText("请在已登录的抖音中打开，等待账号适配完成。"); }); return;
            }
            Page result;
            try { result = read(uid); }
            catch (RuntimeException failure) {
                DouAiLog.failure("history", "submission_read", failure);
                main.post(() -> { if (current(ticket)) summary.setText("发送状态读取失败，请刷新。"); });
                return;
            }
            main.post(() -> {
                if (!current(ticket)) return;
                if (!sameAccount(uid, epoch)) { summary.setText("账号已切换，请刷新。"); return; }
                loadedAccount = uid; loadedEpoch = epoch; page = result;
                render(outcome);
            });
        });
    }

    private Page read(String uid) {
        boolean replies = AutomationHistoryStore.REPLY.equals(kind);
        List<AutomationHistoryStore.Entry> history = new AutomationHistoryStore(context).read(kind);
        Map<String,String> names = historyNames(history, kind, uid);
        Map<String,Integer> types = new HashMap<>();
        Map<String,AutomationHistoryStore.Entry> notices = new HashMap<>();
        if (replies) for (AutomationHistoryStore.Entry item : history) {
            if (!uid.equals(item.location.accountId)) continue;
            if (AutomationHistoryStore.isNoticeReply(item.kind)) notices.put(item.kind + ":" + item.id, item);
            else if (item.id.equals(uid + ":" + item.location.conversationId + ":" + item.location.messageId)) {
                types.put(SubmissionLedger.identity(item.id), item.location.conversationType);
            }
        }
        SubmissionLedger.Snapshot state = ledger.inspect(SubmissionLedger.accountScope(uid), names.keySet(), System.currentTimeMillis());
        List<Status> records = new ArrayList<>();
        for (SubmissionLedger.Entry entry : state.entries) {
            int type = entry.conversationType >= 0 ? entry.conversationType : types.getOrDefault(entry.identity, -1);
            Channel source = !replies ? Channel.AUTO_COMMENT : type == 0 ? Channel.PRIVATE : type == 1 ? Channel.GROUP : Channel.UNKNOWN;
            String name = names.get(entry.identity);
            if (name == null || name.isEmpty()) name = "记录 " + entry.identity.substring(0, 12);
            records.add(new Status(source, name, entry, null));
        }
        String usage = (replies ? "私信 " : "") + state.total + "/" + state.capacity;
        int corrupt = state.corrupt;
        boolean failed = state.storageFailed;
        if (replies && fitsNoticeAccount(uid)) {
            long accountId = Long.parseLong(uid);
            for (Channel channel : List.of(Channel.COMMENT, Channel.DANMAKU)) {
                boolean danmaku = channel == Channel.DANMAKU;
                String source = danmaku ? AutomationHistoryStore.DANMAKU_REPLY : AutomationHistoryStore.COMMENT_REPLY;
                CommentReplyLedger.Snapshot data = CommentReplyLedger.forRecovery(context, danmaku).inspect(accountId);
                usage += (danmaku ? "，弹幕 " : "，评论 ") + data.total() + "/" + data.capacity();
                corrupt += data.corrupt();
                failed |= data.storageFailed();
                for (CommentReplyLedger.Submission record : data.entries()) {
                    AutomationHistoryStore.Entry item = notices.get(source + ":" + record.attempt);
                    String name = item != null && record.incomingId.equals(item.location.messageId) ? item.targetName : "";
                    if (name.isEmpty()) name = "编号 …" + record.incomingId.substring(Math.max(0, record.incomingId.length() - 8));
                    records.add(new Status(channel, name, null, record));
                }
            }
        }
        records.sort(Comparator.comparingLong(Status::timestamp).reversed());
        return new Page(records, "全部账号已用 " + usage
                + (corrupt > 0 ? "，损坏 " + corrupt : "")
                + (state.unassigned > 0 ? "，旧记录未归属 " + state.unassigned : "")
                + (failed ? "\n存储不可用，请检查空间并完全重启抖音。" : ""));
    }

    // IM accepts a 20-digit string UID. The comment and danmaku senders only support positive signed longs.
    private static boolean fitsNoticeAccount(String uid) {
        String limit = Long.toString(Long.MAX_VALUE);
        return uid.length() < limit.length() || uid.length() == limit.length() && uid.compareTo(limit) <= 0;
    }

    private void render(String outcome) {
        tabs.forEach((channel, tab) -> {
            boolean active = channel == filter;
            tab.setSelected(active);
            tab.setTypeface(Typeface.DEFAULT, active ? Typeface.BOLD : Typeface.NORMAL);
            GradientDrawable background = new GradientDrawable();
            background.setColor(active ? 0xFFE1F3ED : 0x00000000);
            background.setCornerRadius(dp(16));
            tab.setBackground(background);
            ModuleTheme.bind(tab);
        });
        if (page == null) return;
        List<Status> records = new ArrayList<>();
        int uncertain = 0;
        for (Status item : page.entries) {
            if (filter != Channel.ALL && item.channel != filter) continue;
            records.add(item);
            if (!"sent".equals(item.status())) uncertain++;
        }
        summary.setText(String.format(java.util.Locale.ROOT, "%s当前账号 %s · %d 条，待核对 %d\n%s",
                outcome.isEmpty() ? "" : outcome + "\n", loadedAccount, records.size(), uncertain, page.health));
        rows.setEntries(records);
        list.setSelection(0);
    }

    static Map<String, String> historyNames(List<AutomationHistoryStore.Entry> history, String kind, String uid) {
        Map<String, String> labels = new HashMap<>();
        for (AutomationHistoryStore.Entry entry : history) {
            if (!kind.equals(entry.kind) || !entry.location.accountId.isEmpty() && !uid.equals(entry.location.accountId)) continue;
            String raw;
            if (AutomationHistoryStore.COMMENT.equals(kind)) {
                raw = "comment:" + uid + ":" + entry.targetId;
                if (entry.targetId.isEmpty() || !entry.id.startsWith(raw + ":")) continue;
            } else {
                if (entry.targetId.isEmpty() || !entry.id.startsWith(uid + ":" + entry.targetId + ":")) continue;
                raw = entry.id;
            }
            labels.put(SubmissionLedger.identity(raw), entry.targetName);
        }
        return labels;
    }

    private boolean validRow(Status entry, int ticket) {
        checkAccount();
        return current(ticket) && page != null && entry.recoverable() && (filter == Channel.ALL || entry.channel == filter);
    }

    private void choose(Status entry, int ticket) {
        if (!validRow(entry, ticket)) return;
        if (confirmation != null) confirmation.dismiss();
        AlertDialog choice = new MiuixDialogBuilder(context, miuix).setTitle("核对发送结果")
                .setMessage(entry.channel.label + " · " + entry.label + "\n"
                        + DateFormat.getDateTimeInstance().format(new Date(entry.timestamp()))
                        + "\n请先在当前账号的抖音记录中核对这次发送。标记成功会保留防重，解除防重会允许后续任务再次发送。本页不会补发。")
                .setNegativeButton("取消", null)
                .setPositiveButton("已核对发送成功", (ignored, which) -> confirm(entry, ticket, true))
                .setNeutralButton("已核对未发送", (ignored, which) -> confirm(entry, ticket, false)).create();
        confirmation = choice; choice.show();
    }

    private void confirm(Status entry, int ticket, boolean sent) {
        if (!validRow(entry, ticket)) return;
        AlertDialog next = new MiuixDialogBuilder(context, miuix).setTitle(sent ? "确认标记成功" : "确认解除防重")
                .setMessage(sent ? "只更新本地发送状态，不会再次提交。" : "仅在已确认没有发送时解除。未知或已发送的记录解除后可能重复发送。")
                .setNegativeButton("取消", null).setPositiveButton("确认", (ignored, which) -> {
                    if (validRow(entry, ticket)) reconcile(entry, sent);
                }).create();
        confirmation = next; next.show();
    }

    private void reconcile(Status entry, boolean sent) {
        DouAiLog.Operation trace = DouAiLog.begin("history", "manual_reconcile");
        trace.stage("ledger_write", "user_declared_sent=" + sent + ";entry_ref=" + DouAiLog.reference(entry.identity()));
        String uid = loadedAccount;
        long epoch = loadedEpoch;
        int ticket = ++generation;
        summary.setText("正在保存核对结果…");
        work = worker.submit(trace.wrap(() -> {
            if (ticket != generation || !sameAccount(uid, epoch)) {
                trace.finish(DouAiLog.Outcome.CANCELLED, "account_or_dialog_changed", "");
                main.post(this::checkAccount);
                return;
            }
            boolean saved = entry.notice != null
                    ? CommentReplyLedger.forRecovery(context, entry.channel == Channel.DANMAKU)
                            .reconcile(entry.notice, Long.parseLong(uid), sent, () -> sameAccount(uid, epoch) && generation == ticket)
                    : ledger.reconcile(entry.message, SubmissionLedger.accountScope(uid), sent, System.currentTimeMillis(),
                            () -> sameAccount(uid, epoch) && generation == ticket && (sent || releaseLegacyGuard(uid, entry.identity())));
            trace.finish(saved ? DouAiLog.Outcome.SUCCESS : DouAiLog.Outcome.UNCONFIRMED, "ledger_reconcile_result", "saved=" + saved + ";remote_delivery=user_asserted;resend=false");
            main.post(trace.wrap(() -> { if (current(ticket)) refresh(saved ? "核对结果已保存，未补发。" : "记录已变化、不可恢复或存储失败，请刷新后重新核对。"); }));
        }));
    }

    private String currentAccount() {
        try { String uid = account.get(); return uid == null ? "" : uid; }
        catch (RuntimeException failure) { return ""; }
    }

    private boolean releaseLegacyGuard(String uid, String identity) {
        if (!AutomationHistoryStore.COMMENT.equals(kind)) return true;
        android.content.SharedPreferences legacy = context.getSharedPreferences("douai_comment_state", Context.MODE_PRIVATE);
        android.content.SharedPreferences.Editor change = legacy.edit();
        boolean found = false;
        for (String key : legacy.getAll().keySet()) {
            if (key.startsWith("comment:" + uid + ":") && SubmissionLedger.identity(key).equals(identity)) {
                change.remove(key); found = true;
            }
        }
        return !found || change.commit();
    }

    private boolean current(int ticket) { return !closed && ticket == generation && dialog.isShowing(); }
    private TextView label(String value) {
        TextView text = new TextView(context); text.setText(value); text.setTextSize(14);
        text.setTextColor(android.graphics.Color.rgb(31, 39, 45));
        ModuleTheme.bind(text);
        text.setPadding(dp(16), dp(10), dp(16), dp(10)); return text;
    }
    private int dp(int value) { return Math.round(value * context.getResources().getDisplayMetrics().density); }
    @Override public void close() {
        if (closed) return;
        closed = true; generation++; if (work != null) work.cancel(false);
        if (accountListener != null) {
            try { accountListener.close(); }
            catch (Exception failure) { DouAiLog.failure("history", "submission_listener_close", failure); }
            accountListener = null;
        }
        clearPage();
    }
    private final class Rows extends BaseAdapter {
        private List<Status> entries = Collections.emptyList();
        void setEntries(List<Status> entries) { this.entries = entries; notifyDataSetChanged(); }
        @Override public int getCount() { return entries.size(); }
        @Override public Status getItem(int position) { return entries.get(position); }
        @Override public long getItemId(int position) { return position; }
        @Override public View getView(int position, View recycled, ViewGroup parent) {
            Status entry = getItem(position);
            int ticket = generation;
            TextView row = recycled instanceof TextView ? (TextView) recycled : label("");
            row.setText(String.format(java.util.Locale.getDefault(), "%1$s · %2$s\n%3$s\n%4$s",
                    entry.channel.label + " · " + entry.label,
                    AutomationHistoryDialog.status(entry.status()), DateFormat.getDateTimeInstance().format(new Date(entry.timestamp())),
                    entry.recoverable() ? "点此核对" : "保留防重"));
            row.setOnClickListener(ignored -> choose(entry, ticket)); return row;
        }
    }
}
