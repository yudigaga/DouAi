package com.douai.module.feature;

import android.content.Context;
import android.content.SharedPreferences;
import com.douai.module.config.SubmissionLedger;

import org.json.JSONException;
import org.json.JSONObject;

import java.time.Clock;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.function.BooleanSupplier;
import java.util.regex.Pattern;

/** Durable, account-scoped claims for incoming comment IDs. Never evicts uncertain sends. */
public final class CommentReplyLedger {
    private static final String FILE = "douai_comment_reply_ledger";
    private static final String PREFIX = "incoming.";
    private static final String PUBLISHED = "published.";
    private static final Pattern RECEIPT_ID = Pattern.compile("[A-Za-z0-9][A-Za-z0-9_-]{0,511}");
    private static final String WATERMARK = "watermark.";
    private static final String BASELINE = "baseline.";
    private static final String INBOX_MODEL = "inbox_model.";
    static final int MAX_ENTRIES = 10_000;
    static final int MAX_ATTEMPTS = 3;
    static final int INBOX_MODEL_VERSION = 4;
    static final long RETRY_DELAY_MILLIS = 60_000L;
    private static final Object LOCK = new Object();
    private static final String SESSION = UUID.randomUUID().toString();
    private static final Set<SharedPreferences> FAILED_RECONCILIATIONS = Collections.newSetFromMap(new WeakHashMap<>());
    private static long writeRevision;
    private final SharedPreferences preferences;
    private final Clock clock;
    private final Committer committer;
    private boolean persistenceFailed;

    interface Committer { boolean commit(SharedPreferences.Editor editor); }

    CommentReplyLedger(Context context) {
        this(context, false);
    }

    CommentReplyLedger(Context context, boolean danmaku) {
        this(preferences(context, danmaku), Clock.systemUTC(), SharedPreferences.Editor::commit);
    }

    private static SharedPreferences preferences(Context context, boolean danmaku) {
        return context.getSharedPreferences(danmaku ? "douai_danmaku_reply_ledger" : FILE, Context.MODE_PRIVATE);
    }

    /** A status reader must never run startup recovery against a live pending claim. */
    public static CommentReplyLedger forRecovery(Context context, boolean danmaku) {
        return new CommentReplyLedger(preferences(context, danmaku), Clock.systemUTC(), SharedPreferences.Editor::commit, false);
    }

    CommentReplyLedger(SharedPreferences preferences, Clock clock, Committer committer) {
        this(preferences, clock, committer, true);
    }

    private CommentReplyLedger(SharedPreferences preferences, Clock clock, Committer committer, boolean startup) {
        this.preferences = preferences;
        this.clock = clock;
        this.committer = committer;
        if (startup) recoverPending();
    }

    boolean initialized(long account) {
        synchronized (LOCK) { return !persistenceFailed && account > 0 && preferences.contains(WATERMARK + account); }
    }

    long watermark(long account) {
        synchronized (LOCK) {
            try { return Math.max(0, preferences.getLong(WATERMARK + account, 0)); }
            catch (ClassCastException ignored) { return 0; }
        }
    }

    long baseline(long account) {
        synchronized (LOCK) {
            try { return Math.max(0, preferences.getLong(BASELINE + account, watermark(account))); }
            catch (ClassCastException ignored) { return watermark(account); }
        }
    }

    /** Replays the original inbox range once after a model change, without releasing any claim. */
    boolean ensureInboxModelVersion(long account) {
        synchronized (LOCK) {
            if (persistenceFailed || account <= 0) return false;
            try {
                if (!preferences.contains(WATERMARK + account)) return false;
                long watermark = preferences.getLong(WATERMARK + account, 0);
                long baseline = preferences.getLong(BASELINE + account, watermark);
                if (watermark < 0 || baseline < 0 || baseline > watermark) {
                    persistenceFailed = true;
                    return false;
                }
                int version = preferences.getInt(INBOX_MODEL + account, 0);
                if (version >= INBOX_MODEL_VERSION) return true;
                return commit(preferences.edit().putLong(WATERMARK + account, baseline)
                        .putInt(INBOX_MODEL + account, INBOX_MODEL_VERSION));
            } catch (RuntimeException ignored) {
                persistenceFailed = true;
                return false;
            }
        }
    }

    /** Establishes the first scan baseline. A failed commit leaves the account uninitialized. */
    void initialize(long account, long sinceSeconds) {
        initialize(account, sinceSeconds, Collections.emptyList());
    }

    /** Atomically remembers the baseline and comments already present, including their shared second. */
    boolean initialize(long account, long sinceSeconds, List<String> baselineIds) {
        if (account <= 0 || sinceSeconds < 0 || baselineIds == null) return false;
        synchronized (LOCK) {
            if (persistenceFailed) return false;
            if (initialized(account)) return true;
            Set<String> unique = new HashSet<>();
            for (String id : baselineIds) {
                if (!validId(id)) return false;
                unique.add(id);
            }
            Map<String, ?> all = preferences.getAll();
            int count = 0;
            for (String stored : all.keySet()) if (stored.startsWith(PREFIX)) count++;
            for (String id : unique) if (!all.containsKey(key(account, id))) count++;
            if (count > MAX_ENTRIES) return false;
            SharedPreferences.Editor editor = preferences.edit().putLong(WATERMARK + account, sinceSeconds)
                    .putLong(BASELINE + account, sinceSeconds)
                    .putInt(INBOX_MODEL + account, INBOX_MODEL_VERSION);
            for (String id : unique) {
                if (!all.containsKey(key(account, id))) {
                    editor.putString(key(account, id), encode(new Record("", "ignored", 1, clock.millis())));
                }
            }
            return commit(editor);
        }
    }

    void advance(long account, long seconds) {
        if (account <= 0 || seconds < 0) return;
        synchronized (LOCK) {
            if (seconds > watermark(account)) commit(preferences.edit().putLong(WATERMARK + account, seconds));
        }
    }

    /** Writes a pending reservation synchronously; false means generation/sending must not begin. */
    boolean claim(long account, String incomingId, String rootId, int threadLimit) {
        return claim(account, incomingId, rootId, threadLimit, "");
    }

    boolean claim(long account, String incomingId, String rootId, int threadLimit, String attempt) {
        if (account <= 0 || !validId(incomingId) || !validId(rootId)) return false;
        if (attempt == null || !attempt.matches("[A-Za-z0-9_-]{0,100}")) return false;
        synchronized (LOCK) {
            if (failed()) return false;
            Map<String, ?> all = preferences.getAll();
            String key = key(account, incomingId);
            Record previous = record(all.get(key));
            long now = clock.millis();
            boolean deferred = previous != null && "deferred".equals(previous.status);
            if (previous != null && !deferred && (!retryable(previous.status) || previous.attempts >= MAX_ATTEMPTS
                    || previous.timestamp > now || now - previous.timestamp < RETRY_DELAY_MILLIS)) return false;
            int count = 0;
            int threadCount = 0;
            for (Map.Entry<String, ?> entry : all.entrySet()) {
                if (!entry.getKey().startsWith(PREFIX)) continue;
                count++;
                Record stored = record(entry.getValue());
                // Corrupt reservations may represent a send. Stop until the data can be inspected.
                if (stored == null || (stored.rootId.isEmpty() && !"ignored".equals(stored.status))) return false;
                if (entry.getKey().startsWith(PREFIX + account + ".") && rootId.equals(stored.rootId)
                        && consumesThread(stored.status)) threadCount++;
            }
            if ((!all.containsKey(key) && count >= MAX_ENTRIES)
                    || (threadLimit > 0 && threadCount >= threadLimit)) return false;
            Record next = new Record(rootId, "pending", previous == null ? 1
                    : deferred ? previous.attempts : previous.attempts + 1, now, attempt);
            return save(key, next);
        }
    }

    /** Call BEFORE invoking the native sender. False means the native request must not be made. */
    boolean submitted(long account, String incomingId) {
        return submitted(account, incomingId, null);
    }

    boolean submitted(long account, String incomingId, String attempt) {
        synchronized (LOCK) {
            if (persistenceFailed) return false;
            String key = key(account, incomingId);
            Record previous = record(preferences.getAll().get(key));
            if (!matches(previous, attempt) || !"pending".equals(previous.status)) return false;
            return save(key, new Record(previous.rootId, "submitted", previous.attempts, clock.millis(), previous.attempt));
        }
    }

    /** Pauses a claim before submission without spending an attempt on foreground/queue/limit changes. */
    void defer(long account, String incomingId) {
        defer(account, incomingId, null);
    }

    void defer(long account, String incomingId, String attempt) {
        if (account <= 0 || !validId(incomingId)) return;
        synchronized (LOCK) {
            String key = key(account, incomingId);
            Record previous = record(preferences.getAll().get(key));
            if (!matches(previous, attempt) || !"pending".equals(previous.status)) return;
            save(key, new Record(previous.rootId, "deferred", previous.attempts, clock.millis(), previous.attempt));
        }
    }

    /** Only the owner that proves its native boundary was never crossed may return a durable pre-send reservation. */
    boolean deferBeforeInvocation(long account, String incomingId, String attempt) {
        if (account <= 0 || !validId(incomingId) || attempt == null || attempt.isEmpty()) return false;
        synchronized (LOCK) {
            if (persistenceFailed) return false;
            String key = key(account, incomingId);
            Record previous = record(preferences.getAll().get(key));
            if (!matches(previous, attempt) || !("submitted".equals(previous.status) || "pending".equals(previous.status))) return false;
            return save(key, new Record(previous.rootId, "deferred", previous.attempts, clock.millis(), previous.attempt));
        }
    }

    /** Definite failure permits a bounded retry. Cancellation is terminal. Unknown results stay claimed. */
    void finish(long account, String incomingId, String status) {
        finish(account, incomingId, status, null);
    }

    void finish(long account, String incomingId, String status, String attempt) {
        finish(account, incomingId, status, attempt, null, null, null);
    }

    void finish(long account, String incomingId, String status, String attempt,
                String aid, String rootId, String publishedCid) {
        if ((aid != null || rootId != null || publishedCid != null) && (attempt == null || attempt.isEmpty())) return;
        if (!"sent".equals(status) && !"failed".equals(status) && !"cancelled".equals(status)
                && !"unknown".equals(status) && !"sending".equals(status)) return;
        synchronized (LOCK) {
            String key = key(account, incomingId);
            Record previous = record(preferences.getAll().get(key));
            if (!matches(previous, attempt) || "sent".equals(previous.status) || "cancelled".equals(previous.status)
                    || "ignored".equals(previous.status)
                    || retryable(previous.status)) return;
            // A timeout may later resolve to success, but cannot become a definite failure accidentally.
            if ("unknown".equals(previous.status) && !"sent".equals(status)) return;
            Record next = new Record(previous.rootId, "sending".equals(status) ? "unknown" : status,
                    previous.attempts, clock.millis(), previous.attempt);
            SharedPreferences.Editor editor = preferences.edit().putString(key, encode(next));
            if ("sent".equals(status) && ("submitted".equals(previous.status) || "unknown".equals(previous.status))
                    && account > 0 && receiptId(aid) && !aid.equals(publishedCid)
                    && validReceipt(incomingId, previous.rootId, rootId, publishedCid)) {
                String receipt = publishedKey(account, aid, publishedCid);
                // Distinct sends cannot both own a CID. A collision permanently invalidates the lookup.
                editor.putString(receipt, preferences.contains(receipt) ? "" : incomingId + "." + attempt + "." + rootId);
            }
            commit(editor);
        }
    }

    String publishedRoot(long account, String aid, String publishedCid) {
        if (account <= 0 || !receiptId(aid) || !receiptId(publishedCid) || aid.equals(publishedCid)) return "";
        synchronized (LOCK) {
            if (persistenceFailed) return "";
            try {
                String receipt = preferences.getString(publishedKey(account, aid, publishedCid), "");
                if (receipt.isEmpty()) return "";
                String[] parts = receipt.split("\\.", 3);
                if (parts.length != 3 || parts[1].isEmpty()) return "";
                Record source = record(preferences.getString(key(account, parts[0]), null));
                return matches(source, parts[1]) && "sent".equals(source.status)
                        && validReceipt(parts[0], source.rootId, parts[2], publishedCid) ? parts[2] : "";
            } catch (ClassCastException corrupt) {
                return "";
            }
        }
    }

    private static String publishedKey(long account, String aid, String publishedCid) {
        return PUBLISHED + account + "." + aid + "." + publishedCid;
    }

    private static boolean validReceipt(String incomingId, String quotaKey, String rootId, String publishedCid) {
        return receiptId(incomingId) && receiptId(quotaKey) && receiptId(rootId) && receiptId(publishedCid)
                && !publishedCid.equals(incomingId) && !publishedCid.equals(rootId) && !publishedCid.equals(quotaKey);
    }

    private static boolean receiptId(String id) {
        return id != null && !"0".equals(id) && RECEIPT_ID.matcher(id).matches();
    }

    /** True also for failed IDs: claim, rather than contains, decides whether a retry is due. */
    boolean contains(long account, String incomingId) {
        synchronized (LOCK) { return account > 0 && validId(incomingId) && preferences.contains(key(account, incomingId)); }
    }

    /** Returns only a fixed status label for diagnostics; never exposes stored comment data. */
    String diagnosticStatus(long account, String incomingId) {
        if (account <= 0 || !validId(incomingId)) return "invalid";
        synchronized (LOCK) {
            return diagnosticStatus(record(preferences.getAll().get(key(account, incomingId))));
        }
    }

    private static String diagnosticStatus(Record stored) {
        if (stored == null) return "missing";
        if (stored.rootId.isEmpty() && !"ignored".equals(stored.status)) return "corrupt";
        return stored.status;
    }

    /** Whether another attempt remains, independently of the retry delay. */
    boolean retryable(long account, String incomingId) {
        if (account <= 0 || !validId(incomingId)) return false;
        synchronized (LOCK) {
            return retryable(record(preferences.getAll().get(key(account, incomingId))));
        }
    }

    private static boolean retryable(Record stored) {
        return stored != null && ("deferred".equals(stored.status)
                || retryable(stored.status) && stored.attempts < MAX_ATTEMPTS);
    }

    /** A durable thread cap is terminal; pending reservations may still fail and release their slot. */
    boolean threadExhausted(long account, String rootId, int limit) {
        return scanIndex(account).threadExhausted(rootId, limit);
    }

    ScanIndex scanIndex(long account) { return new ScanIndex(account); }

    /** One inbox pass can inspect many duplicate events. A claim still reads the latest ledger under LOCK. */
    final class ScanIndex {
        private final long account;
        private final Map<String, Integer> threadCounts = new HashMap<>();
        private Map<String, ?> entries;
        private long revision;

        private ScanIndex(long account) { this.account = account; }

        private void refresh() {
            if (entries != null && revision == writeRevision) return;
            entries = preferences.getAll();
            revision = writeRevision;
            threadCounts.clear();
            String prefix = PREFIX + account + ".";
            for (Map.Entry<String, ?> entry : entries.entrySet()) {
                if (!entry.getKey().startsWith(prefix)) continue;
                Record stored = record(entry.getValue());
                if (stored != null && !"pending".equals(stored.status) && consumesThread(stored.status)) {
                    threadCounts.merge(stored.rootId, 1, Integer::sum);
                }
            }
        }

        boolean threadExhausted(String rootId, int limit) {
            if (account <= 0 || !validId(rootId) || limit <= 0) return false;
            synchronized (LOCK) {
                refresh();
                return threadCounts.getOrDefault(rootId, 0) >= limit;
            }
        }

        String blockingStatus(String incomingId) {
            if (account <= 0 || !validId(incomingId)) return null;
            synchronized (LOCK) {
                refresh();
                Record stored = record(entries.get(key(account, incomingId)));
                return stored == null || retryable(stored) ? null : diagnosticStatus(stored);
            }
        }
    }

    /** Retains every claim: schema replays and durable thread quotas make age-only eviction unsafe. */
    Health health() {
        synchronized (LOCK) {
            int total = 0, submitted = 0, unknown = 0, corrupt = 0, confirmed = 0, pending = 0, retryable = 0;
            for (Map.Entry<String, ?> entry : preferences.getAll().entrySet()) {
                if (!entry.getKey().startsWith(PREFIX)) continue;
                total++;
                Record stored = record(entry.getValue());
                if (stored == null || stored.rootId.isEmpty() && !"ignored".equals(stored.status)) corrupt++;
                else if ("submitted".equals(stored.status)) submitted++;
                else if ("unknown".equals(stored.status)) unknown++;
                else if ("pending".equals(stored.status)) pending++;
                else if (retryable(stored.status) && stored.attempts < MAX_ATTEMPTS || "deferred".equals(stored.status)) retryable++;
                else confirmed++;
            }
            return new Health(total, submitted, unknown, corrupt, confirmed, pending, retryable, failed());
        }
    }

    public static final class Submission {
        public final String incomingId, attempt, status;
        public final long timestamp;
        public final boolean recoverable;
        private final SharedPreferences owner;
        private final long account;
        private final String encoded;

        private Submission(SharedPreferences owner, long account, String incomingId, String encoded, Record value, long now) {
            this.owner = owner;
            this.account = account;
            this.incomingId = incomingId;
            this.encoded = encoded;
            attempt = value.attempt;
            status = value.status;
            timestamp = value.timestamp;
            recoverable = canReconcile(value, now);
        }
    }

    public record Snapshot(List<Submission> entries, int total, int capacity, int corrupt, boolean storageFailed) {}

    public Snapshot inspect(long account) {
        if (account <= 0) throw new IllegalArgumentException("Missing account");
        List<Submission> records = new ArrayList<>();
        String prefix = PREFIX + account + ".";
        synchronized (LOCK) {
            int total = 0, corrupt = 0;
            long now = clock.millis();
            if (failed()) return new Snapshot(List.of(), 0, MAX_ENTRIES, 0, true);
            try {
                for (Map.Entry<String, ?> entry : preferences.getAll().entrySet()) {
                    if (!entry.getKey().startsWith(PREFIX)) continue;
                    total++;
                    if (!entry.getKey().startsWith(prefix)) continue;
                    String incoming = entry.getKey().substring(prefix.length());
                    Record value = record(entry.getValue());
                    if (value == null || !validId(incoming) || "corrupt".equals(diagnosticStatus(value))) {
                        corrupt++;
                        continue;
                    }
                    if (!"submitted".equals(value.status) && !"unknown".equals(value.status) && !"sent".equals(value.status)) continue;
                    records.add(new Submission(preferences, account, incoming, (String)entry.getValue(), value, now));
                }
            } catch (RuntimeException unavailable) {
                return new Snapshot(List.of(), total, MAX_ENTRIES, corrupt, true);
            }
            return new Snapshot(Collections.unmodifiableList(records), total, MAX_ENTRIES, corrupt, false);
        }
    }

    private static boolean canReconcile(Record value, long now) {
        return value != null && ("submitted".equals(value.status) || "unknown".equals(value.status))
                && !value.rootId.isEmpty() && !SESSION.equals(value.session)
                && now >= value.timestamp && now - value.timestamp >= SubmissionLedger.RECOVERY_DELAY_MILLIS;
    }

    /** A local success consumes the thread quota but cannot invent a native published ID. */
    public boolean reconcile(Submission expected, long account, boolean sent, BooleanSupplier current) {
        if (expected == null || !expected.recoverable || expected.owner != preferences || expected.account != account) return false;
        synchronized (LOCK) {
            if (failed()) return false;
            String key = key(account, expected.incomingId);
            try {
                Object raw = preferences.getAll().get(key);
                if (!expected.encoded.equals(raw)) return false;
                Record value = record(raw);
                long now = clock.millis();
                if (!canReconcile(value, now) || !current.getAsBoolean()) return false;
                SharedPreferences.Editor editor = preferences.edit();
                if (sent) editor.putString(key, encode(new Record(value.rootId, "sent", value.attempts, now, value.attempt)));
                else editor.remove(key);
                if (commit(editor)) return true;
                // A failed removal can still be visible in memory to the live scanner.
                FAILED_RECONCILIATIONS.add(preferences);
                return false;
            } catch (RuntimeException unavailable) {
                return false;
            }
        }
    }

    static final class Health {
        final int total, submitted, unknown, corrupt, confirmed, pending, retryable;
        final boolean persistenceFailed;
        Health(int total, int submitted, int unknown, int corrupt, int confirmed, int pending, int retryable, boolean persistenceFailed) {
            this.total = total; this.submitted = submitted; this.unknown = unknown; this.corrupt = corrupt;
            this.confirmed = confirmed; this.pending = pending; this.retryable = retryable; this.persistenceFailed = persistenceFailed;
        }
        boolean blocked() { return persistenceFailed || corrupt > 0 || total >= MAX_ENTRIES; }
        String diagnostic() {
            String reason = persistenceFailed ? "写入失败，已暂停新发送" : corrupt > 0 ? "记录损坏，已暂停新发送"
                    : total >= MAX_ENTRIES ? "容量已满，已暂停新回复" : "账本正常";
            return "评论回复账本：" + reason + "；占用 " + total + "/" + MAX_ENTRIES
                    + "；已提交 " + submitted + "；结果未知 " + unknown + "；损坏 " + corrupt
                    + "。保留防重与线程额度记录，清空发送历史不会释放账本。";
        }
    }

    private boolean save(String key, Record record) {
        return commit(preferences.edit().putString(key, encode(record)));
    }

    private static String encode(Record record) {
        try {
            JSONObject json = new JSONObject().put("root", record.rootId).put("status", record.status)
                    .put("attempts", record.attempts).put("at", record.timestamp).put("attempt", record.attempt);
            if ("submitted".equals(record.status) || "unknown".equals(record.status)) json.put("session", SESSION);
            return json.toString();
        } catch (JSONException impossible) { throw new IllegalStateException(impossible); }
    }

    /** A durable pending record proves the sender had not crossed the submitted-before-send barrier. */
    private void recoverPending() {
        synchronized (LOCK) {
            SharedPreferences.Editor editor = preferences.edit();
            boolean changed = false;
            for (Map.Entry<String, ?> entry : preferences.getAll().entrySet()) {
                if (!entry.getKey().startsWith(PREFIX)) continue;
                Record previous = record(entry.getValue());
                if (previous == null || !"pending".equals(previous.status)) continue;
                editor.putString(entry.getKey(), encode(new Record(previous.rootId, "deferred", previous.attempts,
                        clock.millis(), previous.attempt)));
                changed = true;
            }
            if (changed) commit(editor);
        }
    }

    private boolean failed() {
        return persistenceFailed || FAILED_RECONCILIATIONS.contains(preferences);
    }

    private boolean commit(SharedPreferences.Editor editor) {
        if (failed()) return false;
        // SharedPreferences can update its in-memory map even when disk persistence fails.
        writeRevision++;
        try {
            if (committer.commit(editor)) return true;
        } catch (RuntimeException ignored) { }
        persistenceFailed = true;
        return false;
    }

    private static boolean validId(String id) { return id != null && !id.trim().isEmpty() && id.length() <= 512; }
    private static boolean matches(Record record, String attempt) {
        return record != null && (attempt == null || attempt.equals(record.attempt));
    }
    private static boolean retryable(String status) { return "failed".equals(status) || "deferred".equals(status); }
    private static boolean consumesThread(String status) {
        return "pending".equals(status) || "submitted".equals(status) || "unknown".equals(status)
                || "sent".equals(status);
    }
    private static String key(long account, String incomingId) { return PREFIX + account + "." + incomingId; }

    private static Record record(Object raw) {
        if (raw == null) return null;
        if (raw instanceof String) {
            try {
                JSONObject json = new JSONObject((String) raw);
                String status = json.getString("status");
                String root = json.getString("root");
                int attempts = json.getInt("attempts");
                long at = json.getLong("at");
                String attempt = json.optString("attempt", "");
                String session = json.has("session") ? json.optString("session", "") : null;
                if ((validId(root) || (root.isEmpty() && "ignored".equals(status))) && attempts > 0 && at >= 0
                        && (session == null || json.opt("session") instanceof String && session.matches("[A-Za-z0-9_-]{1,100}"))
                        && attempt.matches("[A-Za-z0-9_-]{0,100}")
                        && ("pending".equals(status) || "submitted".equals(status) || "sent".equals(status)
                        || "unknown".equals(status) || "cancelled".equals(status) || "ignored".equals(status)
                        || retryable(status))) {
                    return new Record(root, status, attempts, at, attempt, session);
                }
            } catch (JSONException ignored) { }
        }
        return new Record("", "unknown", MAX_ATTEMPTS, 0);
    }

    private static final class Record {
        final String rootId;
        final String status;
        final int attempts;
        final long timestamp;
        final String attempt;
        final String session;

        Record(String rootId, String status, int attempts, long timestamp) {
            this(rootId, status, attempts, timestamp, "");
        }

        Record(String rootId, String status, int attempts, long timestamp, String attempt) {
            this(rootId, status, attempts, timestamp, attempt, null);
        }

        Record(String rootId, String status, int attempts, long timestamp, String attempt, String session) {
            this.rootId = rootId;
            this.status = status;
            this.attempts = attempts;
            this.timestamp = timestamp;
            this.attempt = attempt;
            this.session = session;
        }
    }
}
