package com.douai.module.feature;

import android.content.Context;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

/** Immutable pages in the caller's private storage. Only a completed head reference enters settings. */
public final class VoiceCatalogCache {
    private static final String PREFIX = "voice-pages-v1:";
    private static final Executor CLEANUP = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "douai-voice-cache-cleanup");
        thread.setDaemon(true);
        return thread;
    });

    private VoiceCatalogCache() { }

    public record Page(List<VoiceCatalog.Entry> entries, List<String> sourceIds, int sourceCount,
                       boolean hasMore, boolean moreKnown, long total, boolean exact,
                       boolean windowLimited, int nextPage, String nextToken) {
        public static Page breeze(BreezeSpeechClient.VoicePage page) {
            return new Page(page.entries, page.sourceIds, page.sourceCount, page.hasMore, true, page.total,
                    page.total >= 0, false, page.nextPage, page.nextPageToken);
        }

        public static Page fish(FishSpeechClient.VoicePage page, long priorCount) {
            return new Page(page.entries, page.sourceIds, page.sourceCount, page.moreAfter(priorCount),
                    page.moreKnown || page.totalExact, page.total, page.totalExact, page.windowLimited,
                    page.page + 1, "");
        }
    }

    public static final class Snapshot {
        public final Map<String, VoiceCatalog.Entry> entries = new LinkedHashMap<>();
        public final Set<String> sourceIds = new HashSet<>(), tokens = new HashSet<>();
        public int pages, nextPage = 1;
        public long sourceCount, total = -1;
        public boolean hasMore, moreKnown, exact, windowLimited;
        public String nextToken = "";

        private void add(Page page, boolean refresh) {
            for (VoiceCatalog.Entry entry : page.entries) {
                if (refresh) entries.put(entry.id, entry);
                else entries.putIfAbsent(entry.id, entry);
            }
            if (refresh) return;
            sourceIds.addAll(page.sourceIds);
            if (!page.nextToken.isEmpty()) tokens.add(page.nextToken);
            sourceCount += page.sourceCount;
            pages++;
            hasMore = page.hasMore;
            moreKnown = page.moreKnown;
            if (page.total >= 0) total = page.total;
            exact = page.exact;
            windowLimited |= page.windowLimited;
            nextPage = page.nextPage;
            nextToken = page.nextToken;
        }
    }

    public static boolean isPaged(String value) {
        return value != null && value.startsWith(PREFIX);
    }

    private static File file(Context context, String reference) {
        if (context == null || !isPaged(reference)) throw invalid();
        String name = reference.substring(PREFIX.length());
        if (name.length() != 36 || !UUID.fromString(name).toString().equals(name)) throw invalid();
        return new File(new File(context.getNoBackupFilesDir(), "douai-voice-pages"), name);
    }

    public static String writePage(Context context, String queryKey, String previous, Page page) {
        return write(context, queryKey, previous, page, false);
    }

    /** Refreshing a random provider's first page must not move an existing continuation backwards. */
    public static String refreshFirstPage(Context context, String queryKey, String previous, Page page) {
        if (!isPaged(previous)) return writePage(context, queryKey, "", page);
        Snapshot cached = read(context, queryKey, previous);
        if (cached.pages <= 1) return writePage(context, queryKey, "", page);
        List<VoiceCatalog.Entry> changed = new ArrayList<>();
        for (VoiceCatalog.Entry entry : page.entries) {
            VoiceCatalog.Entry old = cached.entries.get(entry.id);
            if (old == null || !old.name.equals(entry.name) || !old.labels.equals(entry.labels)) changed.add(entry);
        }
        if (changed.isEmpty()) return previous;
        return write(context, queryKey, previous,
                new Page(changed, List.of(), 0, false, false, -1, false, false, 0, ""), true);
    }

    private static String write(Context context, String key, String previous, Page page, boolean refresh) {
        String reference = PREFIX + UUID.randomUUID();
        File target = file(context, reference);
        try {
            Files.createDirectories(target.getParentFile().toPath());
            try (FileOutputStream stream = new FileOutputStream(target);
                 DataOutputStream out = new DataOutputStream(new BufferedOutputStream(stream))) {
                out.writeUTF(key);
                out.writeUTF(previous);
                out.writeBoolean(refresh);
                out.writeInt(page.sourceCount);
                out.writeBoolean(page.hasMore);
                out.writeBoolean(page.moreKnown);
                out.writeLong(page.total);
                out.writeBoolean(page.exact);
                out.writeBoolean(page.windowLimited);
                out.writeInt(page.nextPage);
                out.writeUTF(page.nextToken);
                out.writeInt(page.sourceIds.size());
                for (String id : page.sourceIds) out.writeUTF(id);
                out.writeInt(page.entries.size());
                for (VoiceCatalog.Entry entry : page.entries) {
                    out.writeUTF(entry.id);
                    out.writeUTF(entry.name);
                    out.writeInt(entry.labels.size());
                    for (String label : entry.labels) out.writeUTF(label);
                }
                out.flush();
                stream.getFD().sync();
            }
            return reference;
        } catch (IOException failure) {
            try { Files.deleteIfExists(target.toPath()); }
            catch (IOException cleanup) { failure.addSuppressed(cleanup); }
            throw new IllegalArgumentException("音色缓存写入失败，请检查可用空间后重试", failure);
        }
    }

    private record Saved(Page page, boolean refresh) { }

    public static Snapshot read(Context context, String queryKey, String reference) {
        Snapshot result = new Snapshot();
        if (reference == null || reference.isEmpty() || "[]".equals(reference)) return result;
        if (!isPaged(reference)) {
            for (VoiceCatalog.Entry entry : VoiceCatalog.parse(reference, "", "", "")) {
                result.entries.put(entry.id, entry);
            }
            return result;
        }
        ArrayDeque<Saved> pending = new ArrayDeque<>();
        Set<String> visited = new HashSet<>();
        while (!reference.isEmpty()) {
            if (Thread.currentThread().isInterrupted()) throw new CancellationException();
            if (!visited.add(reference)) throw invalid();
            try (DataInputStream in = input(context, reference)) {
                if (!in.readUTF().equals(queryKey)) throw invalid();
                reference = in.readUTF();
                boolean refresh = in.readBoolean();
                int sourceCount = in.readInt();
                boolean hasMore = in.readBoolean(), known = in.readBoolean();
                long total = in.readLong();
                boolean exact = in.readBoolean(), limited = in.readBoolean();
                int nextPage = in.readInt();
                String nextToken = in.readUTF();
                List<String> ids = readStrings(in);
                List<VoiceCatalog.Entry> entries = new ArrayList<>();
                int count = in.readInt();
                if (count < 0 || sourceCount < 0 || nextPage < 0 || hasMore && nextPage == 0) throw invalid();
                for (int i = 0; i < count; i++) {
                    entries.add(new VoiceCatalog.Entry(in.readUTF(), in.readUTF(), readStrings(in)));
                }
                if (in.read() != -1) throw invalid();
                pending.addFirst(new Saved(new Page(entries, ids, sourceCount, hasMore, known, total, exact,
                        limited, nextPage, nextToken), refresh));
            } catch (IOException failure) {
                throw new IllegalArgumentException("音色缓存读取失败，请刷新", failure);
            }
        }
        for (Saved saved : pending) result.add(saved.page, saved.refresh);
        return result;
    }

    public static List<VoiceCatalog.Entry> readEntries(Context context, String queryKey, String sample) {
        return Collections.unmodifiableList(new ArrayList<>(read(context, queryKey, sample).entries.values()));
    }

    private static DataInputStream input(Context context, String reference) throws IOException {
        return new DataInputStream(new BufferedInputStream(new FileInputStream(file(context, reference))));
    }

    private static List<String> readStrings(DataInputStream in) throws IOException {
        int count = in.readInt();
        if (count < 0) throw invalid();
        List<String> values = new ArrayList<>();
        for (int i = 0; i < count; i++) values.add(in.readUTF());
        return values;
    }

    public static void discardAsync(Context context, String reference, boolean includePrevious) {
        retire(context.getApplicationContext(), reference, includePrevious, "");
    }

    public static void retireReplaced(Context context, String previous, String replacement) {
        retire(context.getApplicationContext(), previous, true, replacement);
    }

    private static void retire(Context context, String reference, boolean chain, String replacement) {
        CLEANUP.execute(() -> {
            try {
                if (isPaged(replacement) && reference.equals(parent(context, replacement))) return;
                discard(context, reference, chain);
            } catch (IOException | IllegalArgumentException failure) {
                com.douai.module.diagnostics.DouAiLog.failure("speech_synthesis", "voice_cache_cleanup", failure);
            }
        });
    }

    private static String parent(Context context, String reference) throws IOException {
        try (DataInputStream in = input(context, reference)) {
            in.readUTF();
            return in.readUTF();
        }
    }

    /** An unpublished page can share all of its ancestors with the active list. */
    private static void discard(Context context, String reference, boolean includePrevious) throws IOException {
        while (isPaged(reference)) {
            File page = file(context, reference);
            String previous = includePrevious && page.exists() ? parent(context, reference) : "";
            Files.deleteIfExists(page.toPath());
            reference = previous;
        }
    }

    private static IllegalArgumentException invalid() {
        return new IllegalArgumentException("音色缓存与当前列表不符，请刷新");
    }
}
