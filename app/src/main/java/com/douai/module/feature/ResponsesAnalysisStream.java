package com.douai.module.feature;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.TreeMap;
import java.util.function.Consumer;

/** Bounded Responses SSE decoding for explicit local analysis; never reconnects or exposes events. */
final class ResponsesAnalysisStream {
    static final int MAX_BYTES = 8 * 1024 * 1024;
    // A completed snapshot may include sizeable metadata; the visible result has a separate 4032-char cap.
    static final int MAX_LINE_CHARS = 256 * 1024;
    static final int MAX_EVENT_CHARS = 512 * 1024;
    static final int MAX_FRAMES = 65_536;

    interface IoGuard {
        void check() throws IOException;
        default void generating() {}
        default void textReceived(int chars) {}
        default ReportStream reportStream() { return null; }
    }
    interface PartialText { void accept(String snapshot) throws IOException; }

    /** Read by the waiting caller while the decoder may still be blocked on the next byte. */
    static final class ReportStream {
        private int bytes, events, heartbeats, snapshots;
        private long lastRead, lastEvent, lastProgress;
        private String category = "none", progress = "none";

        synchronized void read(int count) {
            bytes = count;
            lastRead = System.nanoTime();
        }

        synchronized void heartbeat() { heartbeats++; }

        synchronized void event(String type) {
            events++;
            lastEvent = System.nanoTime();
            category = switch (type) {
                case "response.created" -> "created";
                case "response.queued" -> "queued";
                case "response.in_progress" -> "in_progress";
                case "response.output_item.added", "response.content_part.added" -> "added";
                case "response.reasoning_text.delta", "response.reasoning_summary_text.delta",
                        "response.reasoning_summary_part.added" -> "reasoning";
                case "response.output_text.delta" -> "delta";
                case "response.output_text.done", "response.output_item.done", "response.content_part.done" -> "snapshot";
                case "response.completed" -> "completed";
                case "response.failed", "response.incomplete", "error" -> "failed";
                case "ping", "heartbeat" -> "heartbeat";
                default -> "other";
            };
            if (category.equals("heartbeat")) heartbeats++;
        }

        synchronized void advanced() {
            // Repeated acknowledgements are transport activity, not newly generated output.
            if (category.equals("snapshot")) snapshots++;
            if (lastProgress != 0 && (category.equals("created") || category.equals("queued")
                    || category.equals("in_progress")) && category.equals(progress)) return;
            lastProgress = System.nanoTime();
            progress = category;
        }

        private static long age(long now, long timestamp) {
            return timestamp == 0 ? -1 : Math.max(0, now - timestamp) / 1_000_000;
        }

        synchronized String evidence() {
            long now = System.nanoTime();
            // Simple logs retain only the first 160 characters of the operation evidence.
            return "sse_progress=" + progress + ";sse_progress_age_ms=" + age(now, lastProgress)
                    + ";sse_heartbeats=" + heartbeats + ";sse_events=" + events + ";sse_bytes=" + bytes
                    + ";sse_snapshots=" + snapshots + ";sse_last_event=" + category
                    + ";sse_read_age_ms=" + age(now, lastRead) + ";sse_event_age_ms=" + age(now, lastEvent);
        }

        synchronized String label() {
            String state = switch (progress) {
                case "queued" -> "服务报告排队中 · ";
                case "reasoning" -> "收到推理事件 · ";
                default -> "";
            };
            return state + "已收 " + events + " 个事件" + (heartbeats > 0 ? "，心跳 " + heartbeats + " 次" : "")
                    + (lastProgress == 0 ? "，暂无有效进展"
                    : "，距上次有效进展 " + age(System.nanoTime(), lastProgress) / 1000 + " 秒");
        }
    }

    static final class Failure extends IOException {
        enum Kind { INCOMPLETE, EMPTY, OVERLONG, FORMAT }
        final Kind kind;
        final int chars;
        Failure(Kind kind, int chars) {
            super("Responses analysis stream " + kind.name());
            this.kind = kind; this.chars = chars;
        }
    }

    static String read(InputStream source, int maximumChars, IoGuard guard, Consumer<String> diagnostics) throws IOException {
        return read(source, maximumChars, guard, diagnostics, null);
    }

    static String read(InputStream source, int maximumChars, IoGuard guard, Consumer<String> diagnostics,
                       PartialText onPartial) throws IOException {
        return read(source, maximumChars, guard, diagnostics, onPartial, null);
    }

    static String read(InputStream source, int maximumChars, IoGuard guard, Consumer<String> diagnostics,
                       PartialText onPartial, Consumer<JSONObject> usage) throws IOException {
        return new Decoder(source, maximumChars, guard, diagnostics, onPartial, usage).read();
    }

    private static final class Decoder {
        private final int maximumChars;
        private final IoGuard guard;
        private final Consumer<String> diagnostics;
        private final PartialText onPartial;
        private final Consumer<JSONObject> usage;
        private final CountingInput input;
        private final ReportStream report;
        private final OutputParts parts;
        private final StringBuilder data = new StringBuilder();
        private final StringBuilder deltas = new StringBuilder();
        private String eventName = "";
        private int frames;
        private boolean firstText;
        private String lastPartial = "";

        Decoder(InputStream source, int maximumChars, IoGuard guard, Consumer<String> diagnostics, PartialText onPartial,
                Consumer<JSONObject> usage) {
            this.maximumChars = maximumChars;
            this.guard = guard;
            this.diagnostics = diagnostics;
            this.onPartial = onPartial;
            this.usage = usage;
            this.input = new CountingInput(source, guard);
            this.report = guard.reportStream();
            this.parts = report == null ? null : new OutputParts(maximumChars);
        }

        String read() throws IOException {
            Reader reader = new InputStreamReader(input, StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT));
            StringBuilder line = new StringBuilder();
            boolean previousCr = false, first = true;
            try {
                for (int value; (value = reader.read()) != -1;) {
                    if (first) { first = false; if (value == 0xFEFF) continue; }
                    if (value == '\n' && previousCr) { previousCr = false; continue; }
                    if (value == '\n' || value == '\r') {
                        previousCr = value == '\r';
                        String result = line(line.toString());
                        line.setLength(0);
                        if (result != null) return result;
                    } else {
                        previousCr = false;
                        if (line.length() == MAX_LINE_CHARS) throw failure(Failure.Kind.OVERLONG);
                        line.append((char) value);
                    }
                }
                if (line.length() > 0) {
                    String result = line(line.toString());
                    if (result != null) return result;
                }
                // Some compatible relays omit the final blank line; a complete JSON event is still explicit.
                String result = dispatch();
                if (result != null) return result;
                throw failure(Failure.Kind.INCOMPLETE);
            } catch (CharacterCodingException invalidUtf8) {
                throw failure(Failure.Kind.FORMAT);
            }
        }

        private String line(String line) throws IOException {
            guard.check();
            if (line.isEmpty()) return dispatch();
            if (line.charAt(0) == ':') {
                if (report != null) report.heartbeat();
                return null;
            }
            int colon = line.indexOf(':');
            String field = colon < 0 ? line : line.substring(0, colon);
            String value = colon < 0 ? "" : line.substring(colon + 1);
            if (value.startsWith(" ")) value = value.substring(1);
            if ("data".equals(field)) {
                int extra = value.length() + (data.length() == 0 ? 0 : 1);
                if (extra > MAX_EVENT_CHARS - data.length()) throw failure(Failure.Kind.OVERLONG);
                if (data.length() > 0) data.append('\n');
                data.append(value);
            } else if ("event".equals(field)) {
                eventName = knownType(value) || generationType(value) || report != null
                        && (snapshotType(value) || "ping".equals(value) || "heartbeat".equals(value)) ? value : "";
            }
            // id/retry/unknown fields never drive reconnection or become diagnostic text.
            return null;
        }

        private String dispatch() throws IOException {
            guard.check();
            String frame = data.toString().trim();
            String declared = eventName;
            data.setLength(0); eventName = "";
            if (frame.isEmpty()) {
                if (report != null && ("ping".equals(declared) || "heartbeat".equals(declared))) report.heartbeat();
                return null;
            }
            if (++frames > MAX_FRAMES) throw failure(Failure.Kind.OVERLONG);
            if (frames == 1) diagnostic("stream_first_event");
            if ("[DONE]".equals(frame)) throw failure(Failure.Kind.INCOMPLETE);
            try {
                JSONObject event = new JSONObject(frame);
                Object rawType = event.opt("type");
                String type = rawType instanceof String ? (String) rawType : declared;
                if (report != null) {
                    report.event(type);
                    if (!declared.isEmpty() && !declared.equals(type)
                            && (knownType(declared) || snapshotType(declared))) throw failure(Failure.Kind.FORMAT);
                }
                if (generationType(type)) {
                    if (!declared.isEmpty() && !declared.equals(type)) return null;
                    if (type.endsWith(".delta")) {
                        if (event.opt("delta") instanceof String delta && !delta.trim().isEmpty()) generating();
                    } else {
                        JSONObject response = event.optJSONObject("response");
                        if (!event.isNull("error") || response != null && !response.isNull("error")) return null;
                        String status = response == null ? "" : response.optString("status", "");
                        if (status.isEmpty() || "in_progress".equals(status) || "queued".equals(status)) generating();
                    }
                    return null;
                }
                if (report != null && snapshotType(type)) {
                    if (!declared.isEmpty() && !declared.equals(type)) throw failure(Failure.Kind.FORMAT);
                    if (parts.done(type, event)) received(parts.size);
                    return null;
                }
                if (!knownType(type)) return null;
                if (!declared.isEmpty() && !declared.equals(type)) throw failure(Failure.Kind.FORMAT);
                switch (type) {
                    case "response.output_text.delta": {
                        Object delta = event.opt("delta");
                        if (!(delta instanceof String)) throw failure(Failure.Kind.FORMAT);
                        append(deltas, (String) delta);
                        if (!((String) delta).isEmpty()) {
                            if (parts != null) parts.delta(event, (String) delta);
                            received(parts == null ? deltas.length() : parts.size);
                        }
                        publishPartial(deltas.toString());
                        return null;
                    }
                    case "response.completed": {
                        JSONObject response = event.optJSONObject("response");
                        if (response == null || !"completed".equals(response.opt("status"))
                                || report != null && (!event.isNull("error") || !response.isNull("incomplete_details"))
                                || (response.has("error") && response.opt("error") != null && response.opt("error") != JSONObject.NULL)) {
                            throw failure(Failure.Kind.INCOMPLETE);
                        }
                        if (usage != null) usage.accept(event);
                        String completed = completedText(response);
                        String result = parts != null && !parts.finalized.isEmpty() ? parts.validate(completed)
                                : completed.isEmpty() ? deltas.toString() : completed;
                        if (result.trim().isEmpty()) throw failure(Failure.Kind.EMPTY);
                        guard.check();
                        if (report != null) report.advanced();
                        diagnostic("stream_complete", result.length());
                        publishPartial(result);
                        return result;
                    }
                    default:
                        if (usage != null) usage.accept(event);
                        throw failure(Failure.Kind.INCOMPLETE);
                }
            } catch (Failure failure) { throw failure; }
            catch (java.util.concurrent.CancellationException cancelled) { throw cancelled; }
            catch (IOException failure) { throw failure; }
            catch (Exception invalid) { throw failure(Failure.Kind.FORMAT); }
        }

        private void generating() {
            if (report != null) report.advanced();
            guard.generating();
        }

        private void received(int chars) {
            if (report != null) report.advanced();
            guard.textReceived(chars);
            if (!firstText) {
                firstText = true;
                diagnostic("stream_first_text", chars);
            }
        }

        private String completedText(JSONObject response) throws IOException {
            Object direct = response.opt("output_text");
            if (direct instanceof String && !((String) direct).isEmpty()) {
                StringBuilder text = new StringBuilder(); append(text, (String) direct); return text.toString();
            }
            StringBuilder text = new StringBuilder();
            JSONArray output = response.optJSONArray("output");
            if (output != null) for (int index = 0; index < output.length(); index++) {
                JSONObject item = output.optJSONObject(index);
                if (item == null || !"message".equals(item.opt("type"))) continue;
                JSONArray content = item.optJSONArray("content");
                if (content == null) continue;
                for (int blockIndex = 0; blockIndex < content.length(); blockIndex++) {
                    JSONObject block = content.optJSONObject(blockIndex);
                    if (block == null || !"output_text".equals(block.opt("type"))) continue;
                    Object value = block.opt("text");
                    if (!(value instanceof String)) throw failure(Failure.Kind.FORMAT);
                    append(text, (String) value);
                }
            }
            return text.toString();
        }

        private void append(StringBuilder text, String value) throws IOException {
            if (value.length() > maximumChars - text.length()) throw new Failure(Failure.Kind.OVERLONG, text.length() + value.length());
            text.append(value);
        }
        private void publishPartial(String snapshot) throws IOException {
            if (onPartial == null || snapshot.isEmpty() || snapshot.equals(lastPartial)) return;
            guard.check();
            onPartial.accept(snapshot);
            lastPartial = snapshot;
            guard.check();
        }
        private Failure failure(Failure.Kind kind) { return new Failure(kind, deltas.length()); }
        private void diagnostic(String stage) { diagnostic(stage, deltas.length()); }
        private void diagnostic(String stage, int chars) {
            try { diagnostics.accept("transport=stream stage=" + stage + " bytes=" + input.count
                    + " frames=" + frames + " chars=" + chars); }
            catch (RuntimeException ignored) { }
        }
    }

    /** A provider can send the same text at part and item boundaries, then finish without a snapshot. */
    private static final class OutputParts {
        private final TreeMap<Long, StringBuilder> text = new TreeMap<>();
        private final HashSet<Long> finalized = new HashSet<>();
        private final int max;
        private int size;

        OutputParts(int max) { this.max = max; }

        private int index(JSONObject event, String field) throws Failure {
            if (!event.has(field)) return 0;
            if (event.opt(field) instanceof Number value && value.intValue() >= 0
                    && value.intValue() == value.doubleValue()) return value.intValue();
            throw new Failure(Failure.Kind.FORMAT, size);
        }

        private long slot(JSONObject event, int content) throws Failure {
            return ((long) index(event, "output_index") << 32) | content;
        }

        void delta(JSONObject event, String value) throws Failure {
            long key = slot(event, index(event, "content_index"));
            if (finalized.contains(key)) throw new Failure(Failure.Kind.INCOMPLETE, size);
            if (value.length() > max - size) throw new Failure(Failure.Kind.OVERLONG, size + value.length());
            text.computeIfAbsent(key, ignored -> new StringBuilder()).append(value);
            size += value.length();
        }

        boolean done(String type, JSONObject event) throws Failure {
            if (!event.isNull("error")) throw new Failure(Failure.Kind.INCOMPLETE, size);
            if ("response.output_text.done".equals(type))
                return finish(slot(event, index(event, "content_index")), event.opt("text"));
            if ("response.content_part.done".equals(type)) {
                JSONObject part = event.optJSONObject("part");
                return outputText(part) && finish(slot(event, index(event, "content_index")), part.opt("text"));
            }
            JSONObject item = event.optJSONObject("item");
            if (item == null || !"message".equals(item.opt("type"))) return false;
            if (item.has("role") && !"assistant".equals(item.opt("role"))
                    || item.has("status") && !"completed".equals(item.opt("status"))
                    || !item.isNull("error")) throw new Failure(Failure.Kind.INCOMPLETE, size);
            JSONArray parts = item.optJSONArray("content");
            boolean updated = false;
            if (parts != null) for (int i = 0; i < parts.length(); i++) {
                JSONObject part = parts.optJSONObject(i);
                if (outputText(part)) updated |= finish(slot(event, i), part.opt("text"));
            }
            return updated;
        }

        private boolean outputText(JSONObject part) {
            return part != null && "output_text".equals(part.opt("type"));
        }

        private boolean finish(long key, Object value) throws Failure {
            if (!(value instanceof String body)) throw new Failure(Failure.Kind.FORMAT, size);
            StringBuilder prior = text.get(key);
            if (prior == null && body.isEmpty()) return false;
            if (finalized.contains(key)) {
                if (!body.contentEquals(prior)) throw new Failure(Failure.Kind.INCOMPLETE, size);
                return false;
            }
            if (prior != null && !body.startsWith(prior.toString())) throw new Failure(Failure.Kind.INCOMPLETE, size);
            int total = size + body.length() - (prior == null ? 0 : prior.length());
            if (total > max) throw new Failure(Failure.Kind.OVERLONG, total);
            text.put(key, new StringBuilder(body));
            finalized.add(key);
            size = total;
            return true;
        }

        String validate(String completed) throws Failure {
            StringBuilder result = new StringBuilder(size);
            for (StringBuilder part : text.values()) result.append(part);
            if (!completed.isEmpty() && !completed.contentEquals(result))
                throw new Failure(Failure.Kind.INCOMPLETE, size);
            return result.toString();
        }
    }

    private static boolean generationType(String value) {
        return "response.created".equals(value) || "response.in_progress".equals(value) || "response.queued".equals(value)
                || "response.output_item.added".equals(value) || "response.content_part.added".equals(value)
                || "response.reasoning_summary_part.added".equals(value)
                || "response.reasoning_summary_text.delta".equals(value) || "response.reasoning_text.delta".equals(value);
    }

    private static boolean snapshotType(String value) {
        return "response.output_text.done".equals(value) || "response.content_part.done".equals(value)
                || "response.output_item.done".equals(value);
    }

    private static boolean knownType(String value) {
        return "response.output_text.delta".equals(value) || "response.completed".equals(value)
                || "response.failed".equals(value) || "response.incomplete".equals(value) || "error".equals(value);
    }

    private static final class CountingInput extends FilterInputStream {
        private final IoGuard guard;
        private int count;
        CountingInput(InputStream input, IoGuard guard) { super(input); this.guard = guard; }
        @Override public int read() throws IOException {
            guard.check();
            int value = in.read();
            guard.check();
            if (value >= 0 && ++count > MAX_BYTES) throw new Failure(Failure.Kind.OVERLONG, -1);
            if (value >= 0 && guard.reportStream() != null) guard.reportStream().read(count);
            return value;
        }
        @Override public int read(byte[] buffer, int offset, int length) throws IOException {
            guard.check();
            int read = in.read(buffer, offset, length);
            guard.check();
            if (read > 0) {
                if (read > MAX_BYTES - count) throw new Failure(Failure.Kind.OVERLONG, -1);
                count += read;
                if (guard.reportStream() != null) guard.reportStream().read(count);
            }
            return read;
        }
    }
}
