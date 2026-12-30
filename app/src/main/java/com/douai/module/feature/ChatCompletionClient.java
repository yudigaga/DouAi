package com.douai.module.feature;

import com.douai.module.diagnostics.DouAiLog;
import com.douai.module.config.AiModelConfig;
import com.douai.module.config.AiModelSettings;
import com.douai.module.network.ProviderNetwork;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Provider-aware text client for module-local model profiles. */
public final class ChatCompletionClient {
    private static final int MAX_RESPONSE_BYTES = 1024 * 1024;
    private static final int MAX_REPLY_CHARS = 4000;
    private static final int MAX_STRUCTURED_REPLY_CHARS = MAX_REPLY_CHARS + 32;
    private static final ThreadPoolExecutor STREAM_IO = ioWorkers();
    private static final ThreadPoolExecutor STREAM_CLEANUP = cleanupWorkers();
    public static final int MAX_IMAGES_PER_MESSAGE = 4;
    public static final int MAX_ATTACHMENT_CHARS = 32768;
    private static final int MAX_HISTORY_IMAGE_BYTES = 12 * 1024 * 1024;
    private final Map<String, ArrayDeque<HistoryTurn>> history = new LinkedHashMap<>();
    private final ArrayDeque<HistoryTurn> historyOrder = new ArrayDeque<>();
    private final Map<HistoryTurn, HistoryImageBudget.Ticket> historyImageTickets = new IdentityHashMap<>();
    private final HistoryImageBudget historyImageBudget;
    private long historyImageBytes;
    private CommentAiAnalysisMedia.Result commentFrames;
    private HistoryImageBudget.Ticket commentFrameTicket;
    private final Object requestLock = new Object();
    private ActiveRequest activeRequest;
    private long historyEpoch;
    private final TestChatMemory memory;
    private final boolean preserveReply;
    private final Consumer<String> diagnostics;
    private final ConnectionFactory connections;

    interface ConnectionFactory { HttpURLConnection open(URL url) throws IOException; }

    /** Safe transport metadata only; never retains provider text, URLs, headers or a raw cause. */
    public static final class ReplyFailure extends IllegalStateException {
        public enum Kind { HTTP, EMPTY, OVERLONG, FORMAT, INCOMPLETE }
        private final Kind kind;
        private final int httpStatus;
        private final int responseChars;
        private ReplyFailure(Kind kind, int httpStatus, int responseChars) {
            super(kind == Kind.HTTP ? "AI 服务 HTTP " + httpStatus + "；请检查地址、协议、密钥和模型权限"
                    : kind == Kind.EMPTY ? "AI 回复为空" : kind == Kind.OVERLONG ? "AI 回复过长"
                    : kind == Kind.INCOMPLETE ? "AI 回复未完整结束" : "AI 回复格式无法识别");
            this.kind = kind; this.httpStatus = httpStatus; this.responseChars = responseChars;
        }
        public Kind kind() { return kind; }
        public int httpStatus() { return httpStatus; }
        public int responseChars() { return responseChars; }
    }

    /** One text-only request with its own cancellation and no conversation or tool capabilities. */
    public static final class IsolatedTextRequest {
        private static final Pattern JSON_ESCAPES = Pattern.compile("\\\\(?:u([0-9a-fA-F]{4})|([\"\\\\/]))");
        private final ChatCompletionClient client;
        private final AtomicBoolean started = new AtomicBoolean();
        private final AtomicBoolean cancelledBeforeStart = new AtomicBoolean();

        public IsolatedTextRequest() { this(false); }

        public IsolatedTextRequest(boolean preserveReply) {
            this(ProviderNetwork::open, preserveReply);
        }

        IsolatedTextRequest(ConnectionFactory connections) { this(connections, false); }

        IsolatedTextRequest(ConnectionFactory connections, boolean preserveReply) {
            client = new ChatCompletionClient(null, null, HistoryImageBudget.SHARED, connections, preserveReply);
        }

        /** Uses an application-owned instruction and the parent's absolute System.nanoTime() deadline. */
        public String execute(AiModelSettings settings, String modelId, String systemInstruction,
                              String userText, long parentDeadlineNanos, int maxOutputTokens) throws Exception {
            return execute(settings, modelId, systemInstruction, userText, parentDeadlineNanos, maxOutputTokens,
                    MAX_REPLY_CHARS);
        }

        public String execute(AiModelSettings settings, String modelId, String systemInstruction,
                              String userText, long parentDeadlineNanos, int maxOutputTokens, int maxInputChars)
                throws Exception {
            if (!started.compareAndSet(false, true)) throw new IllegalStateException("模型请求已经使用");
            if (cancelledBeforeStart.get() || Thread.currentThread().isInterrupted()) throw cancelled();
            long startedNanos = System.nanoTime();
            if (parentDeadlineNanos - startedNanos <= 0) throw new SocketTimeoutException("AI request deadline exceeded");
            if (systemInstruction == null || systemInstruction.trim().isEmpty() || systemInstruction.length() > MAX_REPLY_CHARS
                    || maxInputChars < 1 || maxInputChars > 160_000
                    || userText == null || userText.trim().isEmpty() || userText.length() > maxInputChars
                    || maxOutputTokens < 1 || maxOutputTokens > 131072) {
                throw new IllegalArgumentException("AI 扩展请求的输入或预算无效");
            }
            AiModelConfig source = selectedProfile(settings, modelId);
            AiModelConfig config = isolatedProfile(source, systemInstruction, maxOutputTokens);
            List<String> secrets = credentials(config);
            if (containsCredential(systemInstruction, secrets) || containsCredential(userText, secrets)) {
                throw new IllegalArgumentException("模型请求文字包含凭据");
            }
            RequestDeadline deadline = new RequestDeadline(startedNanos, config.timeoutSeconds, parentDeadlineNanos);
            String result;
            try {
                result = client.sendBoundedStream(config, "", userText, Collections.emptyList(), "", false,
                        "", ignored -> { }, MAX_STRUCTURED_REPLY_CHARS, null, null, deadline, cancelledBeforeStart);
            } catch (ReplyFailure failure) {
                throw failure;
            } catch (SocketTimeoutException timeout) {
                throw new SocketTimeoutException("AI request deadline exceeded");
            } catch (CancellationException cancellation) {
                throw cancelled();
            } catch (Exception failure) {
                throw new IOException("AI 扩展模型请求失败");
            }
            if (cancelledBeforeStart.get() || Thread.currentThread().isInterrupted()) throw cancelled();
            deadline.remainingMillis();
            if (containsCredential(result, secrets)) throw new IOException("模型回复包含凭据");
            return result;
        }

        public void cancel() {
            cancelledBeforeStart.set(true);
            client.cancelCurrentRequest();
        }

        private static AiModelConfig selectedProfile(AiModelSettings settings, String modelId) {
            if (settings != null && modelId != null && !modelId.isEmpty()) {
                for (AiModelConfig config : settings.configs) if (config.id.equals(modelId)) return config;
            }
            throw new IllegalStateException("所选 AI 扩展模型配置已不存在，请重新选择");
        }

        private static AiModelConfig isolatedProfile(AiModelConfig source, String instruction, int maxOutputTokens) throws Exception {
            try { AiModelConfig.validateAddress(source.apiEndpoint, false); }
            catch (IllegalArgumentException invalid) { throw new IllegalArgumentException("AI 扩展需要有效的 HTTPS 模型地址"); }
            JSONObject headers = new JSONObject();
            for (Map.Entry<String, String> header : source.headers().entrySet()) {
                switch (header.getKey().toLowerCase(Locale.ROOT)) {
                    case "authorization":
                    case "api-key":
                    case "x-api-key":
                    case "x-goog-api-key":
                        headers.put(header.getKey(), header.getValue());
                        break;
                    default:
                        break;
                }
            }
            if (AiModelConfig.ANTHROPIC.equals(source.protocol)) headers.put("anthropic-version", "2023-06-01");
            AiModelConfig config = AiModelConfig.fromJson(new JSONObject()
                    .put("id", source.id).put("name", source.name).put("protocol", source.protocol)
                    .put("responseMode", source.responseMode).put("apiEndpoint", source.apiEndpoint)
                    .put("modelName", source.modelName).put("apiKey", source.apiKey).put("customHeaders", headers.toString())
                    .put("systemPrompt", instruction).put("contextRounds", 0).put("timeoutSeconds", source.timeoutSeconds)
                    .put("maxTokensEnabled", true).put("maxTokens", source.maxTokensEnabled
                            ? Math.min(source.maxTokens, maxOutputTokens) : maxOutputTokens));
            config.validate(true);
            return config;
        }

        private static List<String> credentials(AiModelConfig config) {
            List<String> secrets = new ArrayList<>();
            if (!config.apiKey.isEmpty()) secrets.add(config.apiKey);
            for (Map.Entry<String, String> header : config.headers().entrySet()) {
                if (header.getKey().equalsIgnoreCase("anthropic-version")) continue;
                String value = header.getValue().trim();
                if (value.isEmpty()) continue;
                secrets.add(value);
                if (header.getKey().equalsIgnoreCase("Authorization")) {
                    int separator = value.indexOf(' ');
                    if (separator >= 0) secrets.add(value.substring(separator + 1).trim());
                }
            }
            return secrets;
        }

        private static boolean containsCredential(String text, List<String> secrets) {
            for (String secret : secrets) if (!secret.isEmpty() && text.contains(secret)) return true;
            if (secrets.isEmpty() || text.indexOf('\\') < 0) return false;
            // A generated JSON document may turn escaped text into plaintext after this boundary.
            Matcher matcher = JSON_ESCAPES.matcher(text);
            StringBuffer unescaped = new StringBuffer(text.length());
            while (matcher.find()) {
                String unicode = matcher.group(1);
                String replacement = unicode == null ? matcher.group(2) : String.valueOf((char) Integer.parseInt(unicode, 16));
                matcher.appendReplacement(unescaped, Matcher.quoteReplacement(replacement));
            }
            matcher.appendTail(unescaped);
            for (String secret : secrets) if (!secret.isEmpty() && unescaped.indexOf(secret) >= 0) return true;
            return false;
        }
    }

    public ChatCompletionClient() { this(null, null); }

    public ChatCompletionClient(TestChatMemory memory, Consumer<String> diagnostics) {
        this(memory, diagnostics, HistoryImageBudget.SHARED);
    }

    ChatCompletionClient(TestChatMemory memory, Consumer<String> diagnostics, HistoryImageBudget historyImageBudget) {
        this(memory, diagnostics, historyImageBudget, ProviderNetwork::open, false);
    }

    private ChatCompletionClient(TestChatMemory memory, Consumer<String> diagnostics, HistoryImageBudget historyImageBudget,
                                 ConnectionFactory connections, boolean preserveReply) {
        this.memory = memory;
        this.preserveReply = memory != null || preserveReply;
        this.diagnostics = diagnostics == null ? ignored -> { } : diagnostics;
        this.historyImageBudget = java.util.Objects.requireNonNull(historyImageBudget);
        this.connections = java.util.Objects.requireNonNull(connections);
    }

    private static ThreadPoolExecutor ioWorkers() {
        return new ThreadPoolExecutor(0, 4, 30, TimeUnit.SECONDS, new SynchronousQueue<>(), task -> {
            Thread thread = new Thread(task, "DouAi-stream-io"); thread.setDaemon(true); return thread;
        });
    }

    private static ThreadPoolExecutor cleanupWorkers() {
        ThreadPoolExecutor executor = new ThreadPoolExecutor(2, 2, 30, TimeUnit.SECONDS, new ArrayBlockingQueue<>(8), task -> {
            Thread thread = new Thread(task, "DouAi-stream-cleanup"); thread.setDaemon(true); return thread;
        });
        executor.allowCoreThreadTimeOut(true);
        return executor;
    }

    public List<TestChatMemory.Turn> savedTurns() {
        return memory == null ? Collections.emptyList() : memory.read();
    }

    public synchronized String reply(String conversation, String prompt, AiModelSettings settings) throws Exception {
        return reply(conversation, prompt, Collections.emptyList(), settings);
    }

    public synchronized String reply(String conversation, String prompt, List<ChatImage> images,
                                     AiModelSettings settings) throws Exception {
        return reply(conversation, prompt, images, settings, "");
    }

    public synchronized String reply(String conversation, String prompt, List<ChatImage> images,
                                     AiModelSettings settings, String secondaryPrompt) throws Exception {
        return reply(conversation, prompt, images, settings, secondaryPrompt, true);
    }

    public synchronized String reply(String conversation, String prompt, List<ChatImage> images,
                                     AiModelSettings settings, String secondaryPrompt, boolean remember) throws Exception {
        return reply(conversation, prompt, images, settings, secondaryPrompt, remember, "");
    }

    public synchronized String reply(String conversation, String prompt, List<ChatImage> images,
                                     AiModelSettings settings, String secondaryPrompt, boolean remember,
                                     String document) throws Exception {
        return reply(conversation, prompt, images, settings, secondaryPrompt, remember, document, ignored -> { });
    }

    public synchronized String reply(String conversation, String prompt, List<ChatImage> images,
                                     AiModelSettings settings, String secondaryPrompt, boolean remember,
                                     String document, IntConsumer requestSent) throws Exception {
        return replyWithLimit(conversation, prompt, images, settings, secondaryPrompt, remember, document,
                requestSent, MAX_REPLY_CHARS);
    }

    /** Cumulative visible text for manual chat; partials are provisional until the returned reply validates. */
    public synchronized String replyStreaming(String conversation, String prompt, List<ChatImage> images,
                                             AiModelSettings settings, String secondaryPrompt, boolean remember,
                                             String document, Consumer<String> onPartial) throws Exception {
        return replyWithLimit(conversation, prompt, images, settings, secondaryPrompt, remember, document,
                ignored -> { }, MAX_REPLY_CHARS, onPartial);
    }

    /** Explicit capability for manual chat and comment analysis; automation keeps the text-only APIs. */
    public synchronized String replyWithSearch(String conversation, String prompt, List<ChatImage> images,
                                              AiModelSettings settings, String secondaryPrompt, boolean remember,
                                              String document, DouyinSearch search, Consumer<String> onPartial) throws Exception {
        if (search == null) return replyStreaming(conversation, prompt, images, settings, secondaryPrompt, remember, document, onPartial);
        AiModelConfig config = settings.selected();
        config.validate(true);
        ManualAiToolProtocol.validateParameters(config);
        List<ChatImage> attachments = images == null ? Collections.emptyList() : new ArrayList<>(images);
        if (attachments.size() > MAX_IMAGES_PER_MESSAGE) throw new IllegalArgumentException("每条消息最多 4 张图片");
        for (ChatImage image : attachments) if (image == null) throw new IllegalArgumentException("图片内容为空");
        return sendBoundedStream(config, conversation == null ? "" : conversation, prompt == null ? "" : prompt,
                Collections.unmodifiableList(attachments), secondaryPrompt == null ? "" : secondaryPrompt, remember,
                document == null ? "" : document, ignored -> { }, MAX_REPLY_CHARS, onPartial, search);
    }

    /** Only structured analysis may carry bounded fences/whitespace around its 4000-char canonical JSON. */
    public synchronized String replyStructuredAnalysis(String conversation, String prompt,
                                     AiModelSettings settings, String secondaryPrompt, String document) throws Exception {
        return replyWithLimit(conversation, prompt, Collections.emptyList(), settings, secondaryPrompt, false,
                document, ignored -> { }, MAX_STRUCTURED_REPLY_CHARS);
    }

    /** Tracks only transport milestones. No provisional report text leaves the protocol decoder. */
    public static final class ReportProgress {
        public enum Phase { CONNECTING, SENT, RESPONSE, GENERATING, TEXT }
        private final int intervalSeconds, maxWaitSeconds;
        private volatile RequestDeadline deadline;
        private volatile Phase phase = Phase.CONNECTING;
        private volatile int chars;
        private volatile ResponsesAnalysisStream.ReportStream stream;
        public ReportProgress(AiModelConfig model) {
            intervalSeconds = model.timeoutSeconds;
            maxWaitSeconds = intervalSeconds * (model.streaming() && AiModelConfig.RESPONSES.equals(model.protocol) ? 5 : 2);
        }
        public Phase phase() { return phase; }
        public int chars() { return chars; }
        public String streamEvidence() {
            ResponsesAnalysisStream.ReportStream tracker = stream;
            return tracker == null ? "" : tracker.evidence();
        }
        public String streamLabel() {
            ResponsesAnalysisStream.ReportStream tracker = stream;
            return tracker == null ? "" : tracker.label();
        }
        public int maxWaitSeconds() { return maxWaitSeconds; }
        public long elapsedSeconds() {
            RequestDeadline active = deadline;
            return active == null ? 0 : active.elapsedMillis() / 1000;
        }
        public int remainingSeconds() {
            RequestDeadline active = deadline;
            return active == null ? intervalSeconds : (int) ((active.remainingNanos() + 999_999_999L) / 1_000_000_000L);
        }
    }

    public synchronized String replyLocalReport(String prompt, AiModelSettings settings, String task,
                                               String document, ReportProgress progress) throws Exception {
        return requestReport("local-analytics", prompt, settings.selected(), task, document, progress);
    }

    synchronized String replyLoadedComments(String prompt, AiModelSettings settings, String task,
                                           String document, ReportProgress progress) throws Exception {
        AiModelConfig model = settings.selected();
        model.validate(true);
        return requestReport("loaded-comment-summary", prompt, model, task, document, progress);
    }

    private String requestReport(String conversation, String prompt, AiModelConfig model, String task,
                                 String document, ReportProgress progress) throws Exception {
        RequestDeadline deadline = new RequestDeadline(System.nanoTime(), model.timeoutSeconds, progress);
        progress.deadline = deadline;
        return sendBoundedStream(model, conversation, prompt, Collections.emptyList(), task, false, document,
                ignored -> progress.phase = ReportProgress.Phase.SENT, MAX_STRUCTURED_REPLY_CHARS, null, null, deadline, null);
    }

    /** Bounds one optional analysis operation without changing the configured wire response mode. */
    public synchronized String replyStructuredAnalysisBounded(String conversation, String prompt,
                                     AiModelSettings settings, String secondaryPrompt, String document,
                                     int maximumSeconds) throws Exception {
        if (maximumSeconds < 5 || maximumSeconds > 120) {
            throw new IllegalArgumentException("分析超时上限应为 5 至 120 秒");
        }
        AiModelConfig config = settings.selected();
        config.validate(true);
        AiModelConfig bounded = AiModelConfig.fromJson(config.toJson()
                .put("timeoutSeconds", Math.min(config.timeoutSeconds, maximumSeconds)));
        return sendBoundedStream(bounded, conversation == null ? "" : conversation, prompt == null ? "" : prompt,
                Collections.emptyList(), secondaryPrompt == null ? "" : secondaryPrompt, false,
                document == null ? "" : document, ignored -> { }, MAX_STRUCTURED_REPLY_CHARS, null);
    }

    private String replyWithLimit(String conversation, String prompt, List<ChatImage> images,
                                  AiModelSettings settings, String secondaryPrompt, boolean remember,
                                   String document, IntConsumer requestSent, int maximumReplyChars) throws Exception {
        return replyWithLimit(conversation, prompt, images, settings, secondaryPrompt, remember, document,
                requestSent, maximumReplyChars, null);
    }

    private String replyWithLimit(String conversation, String prompt, List<ChatImage> images,
                                  AiModelSettings settings, String secondaryPrompt, boolean remember,
                                   String document, IntConsumer requestSent, int maximumReplyChars,
                                   Consumer<String> onPartial) throws Exception {
        AiModelConfig config = settings.selected();
        String secondary = secondaryPrompt == null ? "" : secondaryPrompt;
        List<ChatImage> attachments = images == null ? Collections.emptyList() : new ArrayList<>(images);
        if (attachments.size() > MAX_IMAGES_PER_MESSAGE) throw new IllegalArgumentException("每条消息最多 4 张图片");
        for (ChatImage image : attachments) {
            if (image == null) throw new IllegalArgumentException("图片内容为空");
        }
        String conversationValue = conversation == null ? "" : conversation;
        String promptValue = prompt == null ? "" : prompt;
        String documentValue = document == null ? "" : document;
        IntConsumer sent = requestSent == null ? ignored -> { } : requestSent;
        List<ChatImage> fixedAttachments = Collections.unmodifiableList(attachments);
        config.validate(true);
        return sendBoundedStream(config, conversationValue, promptValue, fixedAttachments, secondary,
                remember, documentValue, sent, maximumReplyChars, onPartial);
    }

    /** The caller's deadline never waits for a platform socket read or its potentially blocking close. */
    private String sendBoundedStream(AiModelConfig config, String conversation, String prompt, List<ChatImage> images,
                                       String secondary, boolean remember, String document, IntConsumer sent,
                                       int maximumReplyChars, Consumer<String> onPartial) throws Exception {
        return sendBoundedStream(config, conversation, prompt, images, secondary, remember, document,
                sent, maximumReplyChars, onPartial, null);
    }

    private String sendBoundedStream(AiModelConfig config, String conversation, String prompt, List<ChatImage> images,
                                       String secondary, boolean remember, String document, IntConsumer sent,
                                       int maximumReplyChars, Consumer<String> onPartial, DouyinSearch search) throws Exception {
        return sendBoundedStream(config, conversation, prompt, images, secondary, remember, document, sent,
                maximumReplyChars, onPartial, search, new RequestDeadline(System.nanoTime(), config.timeoutSeconds), null);
    }

    private String sendBoundedStream(AiModelConfig config, String conversation, String prompt, List<ChatImage> images,
                                     String secondary, boolean remember, String document, IntConsumer sent,
                                     int maximumReplyChars, Consumer<String> onPartial, DouyinSearch search,
                                     RequestDeadline deadline, AtomicBoolean cancelledBeforeStart) throws Exception {
        ActiveRequest request = new ActiveRequest(cancelledBeforeStart);
        request.onPartial = onPartial;
        request.usageFeature = usageFeature(conversation, request.trace.featureName());
        request.asynchronous = true;
        FutureTask<String> io = new FutureTask<>(() -> {
            if (cancelledBeforeStart != null) {
                ensureActive(request);
                deadline.remainingMillis();
            }
            return search == null
                    ? send(config, conversation, prompt, images, secondary, remember, document, sent, maximumReplyChars, request, deadline)
                    : sendWithSearch(config, conversation, prompt, images, secondary, remember, document, search, request, deadline);
        });
        request.io = io;
        synchronized (requestLock) { ensureActive(request); activeRequest = request; }
        try {
            if (STREAM_CLEANUP.getQueue().remainingCapacity() == 0) throw new RejectedExecutionException();
            STREAM_IO.execute(io);
            String result = deadline.await(io);
            synchronized (requestLock) {
                ensureActive(request);
                deadline.remainingMillis();
                if (request.commitHistory != null) request.commitHistory.run();
            }
            if (request.ownsTrace) request.trace.finish(DouAiLog.Outcome.SUCCESS, "model_stream_validated", "chars=" + result.length() + ";deadline_and_cancel_checks_passed=true");
            return result;
        } catch (TimeoutException timeout) {
            request.timedOut = true;
            request.trace.stage("model_timeout", "deadline_seconds=" + TimeUnit.NANOSECONDS.toSeconds(deadline.budget)
                    + ";configured_seconds=" + config.timeoutSeconds + ";elapsed_ms=" + deadline.elapsedMillis()
                    + ";remote_result=unknown");
            if (request.ownsTrace) request.trace.finish(DouAiLog.Outcome.TIMED_OUT, "model_timeout", "remote_result=unknown");
            // Fence late results immediately; even interrupt/close work stays off the waiting caller.
            io.cancel(false);
            ensureActive(request);
            throw new java.net.SocketTimeoutException("AI request deadline exceeded");
        } catch (InterruptedException interrupted) {
            if (request.ownsTrace) request.trace.finish(DouAiLog.Outcome.CANCELLED, "model_wait_interrupted", "remote_result=unknown");
            request.cancelled = true;
            io.cancel(false);
            Thread.currentThread().interrupt();
            throw cancelled();
        } catch (ExecutionException failed) {
            if (request.ownsTrace) request.trace.finish(DouAiLog.Outcome.FAILED, "model_io_failed", "cause_type=" + (failed.getCause() == null ? "none" : failed.getCause().getClass().getSimpleName()));
            ensureActive(request);
            Throwable cause = failed.getCause();
            if (cause instanceof Exception) throw (Exception) cause;
            throw new IllegalStateException("AI request I/O did not complete");
        } catch (CancellationException cancelled) {
            if (request.ownsTrace) request.trace.finish(DouAiLog.Outcome.CANCELLED, "model_cancelled", "remote_result=unknown");
            ensureActive(request);
            throw cancelled();
        } catch (RejectedExecutionException busy) {
            if (request.ownsTrace) request.trace.finish(DouAiLog.Outcome.FAILED, "model_executor_busy", "request_io_started=false");
            throw new IllegalStateException("AI 请求繁忙，请稍后重试");
        } finally {
            io.cancel(false);
            ModelUsageStore.Attempt lastUsage;
            synchronized (requestLock) {
                lastUsage = request.usage;
                request.commitHistory = null;
                if (activeRequest == request) activeRequest = null;
            }
            if (lastUsage != null) lastUsage.finish(false);
            cancelSearch(request);
            releaseAsync(request, false);
        }
    }

    /** Automatic replies enter model context only after the host acknowledges sending. */
    public void rememberReply(String conversation, String prompt, List<ChatImage> images,
                              AiModelSettings settings, String secondaryPrompt, String answer) throws Exception {
        AiModelConfig config = settings.selected();
        if (config.contextRounds == 0) return;
        synchronized (requestLock) {
            rememberTurn(new HistoryTurn(historyKey(conversation, config), prompt,
                    Collections.unmodifiableList(new ArrayList<>(images)), answer), config.contextRounds);
        }
    }

    CommentAiAnalysisMedia.Result commentFrames() {
        synchronized (historyImageBudget) { return commentFrames; }
    }

    record CommentAnswer(String text, Runnable accept) {}

    /** Wait for the native finish event before remembering an answer or retaining sampled frames. */
    synchronized CommentAnswer replyCommentAnalysis(String conversation, int rank, String prompt, String document,
            CommentAiAnalysisMedia.Result media, boolean retainFrames, AiModelSettings settings, String instructions, DouyinSearch search,
            Consumer<String> partials, Runnable checkCurrent) throws Exception {
        AiModelConfig config = settings.selected();
        String key = historyKey(conversation, config);
        final long epoch;
        synchronized (requestLock) {
            epoch = historyEpoch;
            synchronized (historyImageBudget) {
                ArrayDeque<HistoryTurn> turns = history.get(key);
                // A native retry replaces the current turn instead of asking about its previous answer.
                if (turns != null && turns.peekLast() != null && turns.peekLast().commentRank == rank)
                    discardTurn(turns.peekLast());
            }
        }
        String context = document + "\n" + media.document;
        String answer = replyWithSearch(conversation, prompt, media.images, settings, instructions, false,
                context, search, partials);
        checkCurrent.run();
        synchronized (requestLock) { if (epoch != historyEpoch) throw cancelled(); }
        return pendingCommentAnswer(key, rank, prompt, context, media.videoFrames() ? List.of() : media.images,
                answer, config.contextRounds, retainFrames && media.videoFrames() ? media : null, epoch);
    }

    CommentAnswer commentTextFallback(String conversation, int rank, String prompt, String answer,
                                      AiModelSettings settings) throws Exception {
        AiModelConfig config = settings.selected();
        String key = historyKey(conversation, config);
        synchronized (requestLock) {
            return pendingCommentAnswer(key, rank, prompt, "", List.of(), answer, config.contextRounds, null, historyEpoch);
        }
    }

    private CommentAnswer pendingCommentAnswer(String key, int rank, String prompt, String document, List<ChatImage> images,
                                               String answer, int rounds, CommentAiAnalysisMedia.Result frames, long epoch) {
        HistoryTurn turn = rounds > 0 ? new HistoryTurn(key, prompt, document, images, answer, rank) : null;
        return new CommentAnswer(answer, () -> {
            synchronized (requestLock) {
                if (epoch != historyEpoch) return;
                if (turn != null) rememberTurn(turn, rounds);
                if (frames != null) retainCommentFrames(frames);
            }
        });
    }

    private void retainCommentFrames(CommentAiAnalysisMedia.Result frames) {
        synchronized (historyImageBudget) {
            if (commentFrames != null) return;
            long raw = 0;
            for (ChatImage image : frames.images) raw += image.sizeBytes();
            if (raw + historyImageBytes > MAX_HISTORY_IMAGE_BYTES) return;
            commentFrameTicket = historyImageBudget.retain(this, frames, retainedBytes(frames.images));
            if (commentFrameTicket != null) {
                commentFrames = frames;
                historyImageBytes += raw;
            }
        }
    }

    private void discardCommentFrames() {
        if (commentFrames == null) return;
        for (ChatImage image : commentFrames.images) historyImageBytes -= image.sizeBytes();
        historyImageBudget.release(commentFrameTicket);
        commentFrames = null;
        commentFrameTicket = null;
    }

    /** Cancels without waiting for the serialized reply operation. */
    public void cancelCurrentRequest() {
        HttpURLConnection connection;
        InputStream input;
        ActiveRequest request;
        DouyinSearch.Request search;
        synchronized (requestLock) {
            if (activeRequest == null) return;
            request = activeRequest;
            request.cancelled = true;
            request.trace.stage("model_cancel_requested", "asynchronous=" + request.asynchronous + ";remote_result=unknown");
            connection = request.connection;
            input = request.input;
            search = request.search;
        }
        if (search != null) try { search.cancel(); } catch (RuntimeException ignored) { }
        if (request.asynchronous) {
            if (request.io != null) request.io.cancel(false);
            releaseAsync(request, false);
        } else release(connection, input);
    }

    private String sendWithSearch(AiModelConfig config, String conversation, String prompt, List<ChatImage> images,
                                  String secondary, boolean remember, String document, DouyinSearch search,
                                  ActiveRequest request, RequestDeadline deadline) throws Exception {
        if (prompt.trim().isEmpty() && images.isEmpty() && document.trim().isEmpty()) throw new IllegalArgumentException("消息不能为空");
        if (prompt.length() > 4000) throw new IllegalArgumentException("消息最多 4000 个字符");
        if (document.length() > MAX_ATTACHMENT_CHARS) throw new IllegalArgumentException("附件文本最多 32768 个字符");
        String key = historyKey(conversation, config);
        long savedEpoch = memory == null ? 0 : memory.epoch();
        long epoch;
        List<HistoryTurn> prior;
        synchronized (requestLock) {
            ensureActive(request); epoch = historyEpoch;
            if (memory != null) {
                prior = new ArrayList<>();
                for (TestChatMemory.Turn turn : memory.read()) prior.add(new HistoryTurn(key, turn.prompt, turn.document, turn.images, turn.answer));
            } else synchronized (historyImageBudget) {
                ArrayDeque<HistoryTurn> previous = history.get(key);
                if (previous != null) while (previous.size() > config.contextRounds) discardTurn(previous.peekFirst());
                prior = previous == null ? Collections.emptyList() : new ArrayList<>(previous);
            }
        }
        JSONObject body = requestBody(config, prior, withDocument(prompt, document), images, secondary);
        Map<String, String> queriesById = new LinkedHashMap<>(), cachedResults = new LinkedHashMap<>();
        int searches = 0;
        try {
            for (int round = 0; round < 3; round++) {
                ensureActive(request); deadline.remainingMillis();
                ManualAiToolProtocol.configure(body, config.protocol, round < 2 && searches < 2);
                request.trace.stage("manual_model_round", "round=" + (round + 1) + ";search_attempts=" + searches);
                ManualAiToolProtocol.Turn turn = sendManualRound(config, body, request, deadline);
                ensureActive(request); deadline.remainingMillis();
                if (turn.calls.isEmpty()) {
                    String answer = turn.text;
                    publishPartial(request, deadline, answer);
                    synchronized (requestLock) {
                        ensureActive(request); deadline.remainingMillis();
                        request.commitHistory = () -> {
                            if (remember && config.contextRounds > 0 && epoch == historyEpoch) {
                                if (memory != null) memory.append(savedEpoch, new TestChatMemory.Turn(prompt, document, images, answer));
                                else rememberTurn(new HistoryTurn(key, prompt, document, images, answer), config.contextRounds);
                            }
                        };
                    }
                    return answer;
                }
                if (round == 2) throw new ReplyFailure(ReplyFailure.Kind.INCOMPLETE, 200, -1);
                List<String> results = new ArrayList<>();
                for (ManualAiToolProtocol.Call call : turn.calls) {
                    ensureActive(request); deadline.remainingMillis();
                    String priorQuery = queriesById.get(call.id);
                    if (call.correlated && priorQuery != null && !priorQuery.equals(call.query)) throw new ReplyFailure(ReplyFailure.Kind.FORMAT, 200, -1);
                    if (call.correlated) queriesById.put(call.id, call.query);
                    String result = cachedResults.get(call.query);
                    if (result == null) {
                        if (searches == 2) result = toolError("search_limit_reached");
                        else {
                            searches++;
                            result = runSearch(search, call.query, request, deadline);
                        }
                        cachedResults.put(call.query, result);
                    }
                    results.add(result);
                }
                ManualAiToolProtocol.appendResults(body, config.protocol, turn, results);
            }
            throw new ReplyFailure(ReplyFailure.Kind.INCOMPLETE, 200, -1);
        } catch (ResponsesAnalysisStream.Failure failure) {
            throw manualFailure(failure);
        } finally {
            cancelSearch(request);
        }
    }

    private ManualAiToolProtocol.Turn sendManualRound(AiModelConfig config, JSONObject body, ActiveRequest request,
                                                     RequestDeadline deadline) throws Exception {
        String endpoint = requestEndpoint(config, config.modelName);
        ModelUsageStore.Attempt usage = beginUsage(config, request);
        HttpURLConnection connection = null;
        boolean success = false;
        try {
            connection = connections.open(new URL(endpoint));
            HttpURLConnection wire = connection;
            synchronized (requestLock) { ensureActive(request); request.connection = connection; request.input = null; }
            configure(connection, config);
            connection.setConnectTimeout(deadline.remainingMillis()); deadline.beforeIo(request, connection);
            connection.setRequestMethod("POST"); connection.setDoOutput(true);
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            if (config.streaming()) connection.setRequestProperty("Accept", "text/event-stream");
            setAuthentication(connection, config, endpoint);
            long bodyBytes = JsonRequestBody.byteLength(body, () -> { ensureActive(request); deadline.remainingMillis(); });
            connection.setFixedLengthStreamingMode(bodyBytes);
            try (java.io.OutputStream output = connection.getOutputStream()) {
                JsonRequestBody.write(body, output, () -> { ensureActive(request); deadline.remainingMillis(); });
            }
            request.trace.stage("model_transport_sent", "body_bytes=" + bodyBytes + ";business_success=false");
            deadline.beforeIo(request, connection);
            int status = connection.getResponseCode();
            if (status < 200 || status >= 300) throw httpFailure(status);
            InputStream input = connection.getInputStream();
            synchronized (requestLock) { ensureActive(request); request.input = input; }
            InputStream guarded = new FilterInputStream(input) {
                @Override public int read() throws IOException { deadline.beforeIo(request, wire); int value = super.read(); deadline.beforeIo(request, wire); return value; }
                @Override public int read(byte[] b, int o, int n) throws IOException { deadline.beforeIo(request, wire); int value = super.read(b, o, n); deadline.beforeIo(request, wire); return value; }
            };
            String type = connection.getContentType();
            ManualAiToolProtocol.Turn turn;
            if (config.streaming() && type != null && type.toLowerCase(java.util.Locale.ROOT).contains("text/event-stream")) {
                turn = ManualAiToolProtocol.stream(config.protocol, guarded, preserveReply,
                        () -> deadline.beforeIo(request, wire), text -> publishPartial(request, deadline, text),
                        frame -> usage.tokens.accept(config.protocol, frame));
            } else {
                String response = readBounded(guarded, MAX_RESPONSE_BYTES);
                acceptJsonUsage(usage, config.protocol, response);
                turn = ManualAiToolProtocol.json(config.protocol, response, preserveReply);
            }
            ensureActive(request);
            success = true;
            return turn;
        } catch (ResponsesAnalysisStream.Failure failure) { throw manualFailure(failure); }
        finally {
            usage.finish(success);
            releaseAsync(request, true);
            synchronized (requestLock) { if (request.connection == connection) { request.connection = null; request.input = null; } }
        }
    }

    private String runSearch(DouyinSearch search, String query, ActiveRequest request, RequestDeadline deadline) throws Exception {
        DouyinSearch.Request operation = null;
        try {
            operation = search.prepare(query, 5);
            if (operation == null) return toolError("search_unavailable");
            try {
                synchronized (requestLock) {
                    request.search = operation;
                    ensureActive(request);
                    deadline.remainingMillis();
                }
            } catch (CancellationException | java.net.SocketTimeoutException fenced) {
                if (fenced instanceof java.net.SocketTimeoutException) request.timedOut = true;
                try { operation.cancel(); } catch (RuntimeException ignored) { }
                synchronized (requestLock) { if (request.search == operation) request.search = null; }
                throw fenced;
            }
            DouyinSearch.Result result = operation.run(deadline.endNanos());
            ensureActive(request); deadline.remainingMillis();
            if (result == null) return toolError("search_unavailable");
            JSONArray items = new JSONArray();
            for (DouyinSearch.Item item : result.items) {
                if (item == null) continue;
                if (items.length() == 5) break;
                items.put(new JSONObject().put("awemeId", clipped(item.awemeId, 128)).put("title", clipped(item.title, 500))
                        .put("authorName", clipped(item.authorName, 100)).put("shareUrl", clipped(item.shareUrl, 1024))
                        .put("summary", clipped(item.summary, 1000)));
            }
            JSONObject output = new JSONObject().put("ok", true).put("query", query).put("items", items);
            while (output.toString().length() > 8000 && items.length() > 0) items.remove(items.length() - 1);
            return output.toString();
        } catch (CancellationException cancelled) { throw cancelled; }
        catch (java.net.SocketTimeoutException timeout) { request.timedOut = true; throw timeout; }
        catch (InterruptedException cancelled) { Thread.currentThread().interrupt(); throw cancelled(); }
        catch (Exception unavailable) { ensureActive(request); deadline.remainingMillis(); return toolError("search_unavailable"); }
        finally {
            boolean cancelOperation;
            synchronized (requestLock) {
                cancelOperation = request.search == operation
                        && (request.cancelled || request.timedOut || Thread.currentThread().isInterrupted());
                if (request.search == operation) request.search = null;
            }
            if (cancelOperation && operation != null) try { operation.cancel(); } catch (RuntimeException ignored) { }
        }
    }

    private static String clipped(String text, int maximum) { return text == null ? "" : text.substring(0, Math.min(maximum, text.length())); }
    private static String toolError(String code) { return "{\"ok\":false,\"error\":\"" + code + "\",\"items\":[]}"; }
    private static ReplyFailure manualFailure(ResponsesAnalysisStream.Failure failure) {
        ReplyFailure.Kind kind = failure.kind == ResponsesAnalysisStream.Failure.Kind.INCOMPLETE ? ReplyFailure.Kind.INCOMPLETE
                : failure.kind == ResponsesAnalysisStream.Failure.Kind.EMPTY ? ReplyFailure.Kind.EMPTY
                : failure.kind == ResponsesAnalysisStream.Failure.Kind.OVERLONG ? ReplyFailure.Kind.OVERLONG : ReplyFailure.Kind.FORMAT;
        return new ReplyFailure(kind, 200, failure.chars);
    }

    private void cancelSearch(ActiveRequest request) {
        DouyinSearch.Request pending;
        synchronized (requestLock) { pending = request.search; request.search = null; }
        if (pending != null) try { pending.cancel(); } catch (RuntimeException ignored) { }
    }

    /** Pending replies cannot restore context after it has been cleared. */
    public void clearHistory() {
        synchronized (requestLock) {
            historyEpoch++;
            synchronized (historyImageBudget) {
                discardCommentFrames();
                for (HistoryImageBudget.Ticket ticket : historyImageTickets.values()) historyImageBudget.release(ticket);
                historyImageTickets.clear();
                history.clear();
                historyOrder.clear();
                historyImageBytes = 0;
            }
            if (memory != null) memory.clear();
        }
    }

    public static List<String> fetchModels(AiModelConfig config) throws Exception {
        return new ModelCatalogRequest().fetch(config);
    }

    /** One catalog operation; cancellation also releases a blocked HTTP connection. */
    public static final class ModelCatalogRequest {
        private boolean cancelled;
        private boolean started;
        private HttpURLConnection connection;

        public List<String> fetch(AiModelConfig config) throws Exception {
            synchronized (this) {
                ensureActive();
                if (started) throw new IllegalStateException("模型列表请求已启动");
                started = true;
            }
            config.validate(false);
            String url = modelsEndpoint(config);
            HttpURLConnection opened = ProviderNetwork.open(new URL(url));
            try {
                synchronized (this) {
                    ensureActive();
                    connection = opened;
                }
                configure(opened, config);
                opened.setRequestMethod("GET");
                setAuthentication(opened, config, url);
                ensureActive();
                int status = opened.getResponseCode();
                String body = readResponse(opened, status);
                ensureActive();
                if (status < 200 || status >= 300) throw httpFailure(status);
                List<String> models = parseModelIds(config.protocol, body);
                ensureActive();
                return models;
            } catch (Exception failure) {
                ensureActive();
                throw failure;
            } finally {
                synchronized (this) {
                    if (connection == opened) connection = null;
                }
                opened.disconnect();
            }
        }

        public void cancel() {
            HttpURLConnection active;
            synchronized (this) {
                cancelled = true;
                active = connection;
            }
            if (active != null) active.disconnect();
        }

        private synchronized void ensureActive() {
            if (cancelled || Thread.currentThread().isInterrupted()) throw cancelled();
        }
    }

    public static String requestEndpoint(AiModelConfig config, String model) {
        String base = config.apiEndpoint.replaceAll("/+$", "");
        switch (config.protocol) {
            case AiModelConfig.CHAT: return appendSuffix(base, "chat/completions");
            case AiModelConfig.RESPONSES: return appendSuffix(base, "responses");
            case AiModelConfig.ANTHROPIC: return appendSuffix(base, "messages");
            case AiModelConfig.GEMINI:
                String operation = config.streaming() ? ":streamGenerateContent" : ":generateContent";
                // A configured full Gemini operation must switch together with the response mode.
                if (base.matches(".*/models/[^/]+:(?:streamGenerateContent|generateContent)(?:\\?alt=sse)?$"))
                    base = stripOperation(base, config.protocol);
                String endpoint = appendSuffix(base, "models/" + encodePath(model) + operation);
                return config.streaming() ? endpoint + "?alt=sse" : endpoint;
            default: throw new IllegalArgumentException("不支持的接口协议");
        }
    }

    /** Returns the provider base with the selected protocol's terminal operation removed. */
    public static String providerBase(AiModelConfig config) {
        return stripOperation(config.apiEndpoint, config.protocol);
    }

    public static String modelsEndpoint(AiModelConfig config) {
        if (!config.modelsEndpoint.isEmpty()) return config.modelsEndpoint;
        String base = providerBase(config);
        switch (config.protocol) {
            case AiModelConfig.ANTHROPIC:
            case AiModelConfig.GEMINI:
                return appendSuffix(base, "models");
            case AiModelConfig.CHAT:
            case AiModelConfig.RESPONSES:
                return appendSuffix(base, "models");
            default: throw new IllegalArgumentException("不支持的接口协议");
        }
    }

    private String send(AiModelConfig config, String conversation, String prompt,
                                     List<ChatImage> images, String secondaryPrompt, boolean remember,
                                     String document, IntConsumer requestSent, int maximumReplyChars,
                                      ActiveRequest request, RequestDeadline deadline) throws Exception {
        if (Thread.currentThread().isInterrupted()) throw cancelled();
        config.validate(true);
        if (prompt.trim().isEmpty() && images.isEmpty() && document.trim().isEmpty()) throw new IllegalArgumentException("消息不能为空");
        if (prompt.length() > 4000) throw new IllegalArgumentException("消息最多 4000 个字符");
        if (document.length() > MAX_ATTACHMENT_CHARS) throw new IllegalArgumentException("附件文本最多 32768 个字符");
        String url = requestEndpoint(config, config.modelName);
        List<HistoryTurn> prior;
        String historyKey = historyKey(conversation, config);
        int rounds = config.contextRounds;
        long epoch;
        long savedEpoch = memory == null ? 0 : memory.epoch();
        synchronized (requestLock) {
            ensureActive(request);
            epoch = historyEpoch;
            if (memory != null) {
                List<HistoryTurn> saved = new ArrayList<>();
                for (TestChatMemory.Turn turn : memory.read()) {
                    saved.add(new HistoryTurn(historyKey, turn.prompt, turn.document, turn.images, turn.answer));
                }
                prior = Collections.unmodifiableList(saved);
            } else {
                synchronized (historyImageBudget) {
                    ArrayDeque<HistoryTurn> previous = history.get(historyKey);
                    if (previous != null) {
                        while (previous.size() > rounds) discardTurn(previous.peekFirst());
                    }
                    // HistoryTurn payloads are immutable; eviction never mutates an admitted request.
                    prior = previous == null ? Collections.emptyList()
                            : Collections.unmodifiableList(new ArrayList<>(previous));
                }
            }
            activeRequest = request;
        }
        HttpURLConnection connection = null;
        ModelUsageStore.Attempt usage = null;
        boolean success = false;
        request.trace.stage("model_transport_prepare", "protocol=" + config.protocol + ";streaming=" + config.streaming() + ";images=" + images.size() + ";history_rounds=" + prior.size() + ";prompt_chars=" + prompt.length() + ";document_chars=" + document.length());
        try {
            ensureActive(request);
            diagnostic(config, secondaryPrompt, prior.size(), "prepare", 0);
            JSONObject body = requestBody(config, prior, withDocument(prompt, document), images, secondaryPrompt);
            usage = beginUsage(config, request);
            connection = deadline != null && deadline.report != null
                    ? ProviderNetwork.openReport(new URL(url)) : connections.open(new URL(url));
            synchronized (requestLock) {
                request.connection = connection;
                ensureActive(request);
            }
            configure(connection, config);
            if (deadline != null) {
                connection.setConnectTimeout(deadline.remainingMillis());
                deadline.beforeIo(request, connection);
            }
            connection.setRequestMethod("POST");
            connection.setDoOutput(true);
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            if (config.streaming()) connection.setRequestProperty("Accept", "text/event-stream");
            setAuthentication(connection, config, url);
            long bodyBytes = JsonRequestBody.byteLength(body, () -> ensureActive(request));
            connection.setFixedLengthStreamingMode(bodyBytes);
            ensureActive(request);
            try (java.io.OutputStream output = connection.getOutputStream()) {
                JsonRequestBody.write(body, output, () -> ensureActive(request));
            }
            request.trace.stage("model_transport_sent", "body_bytes=" + bodyBytes + ";business_success=false");
            try { request.trace.wrap(() -> requestSent.accept(images.size())).run(); }
            catch (RuntimeException ignored) { }
            diagnostic(config, secondaryPrompt, prior.size(), "sent", 0);
            ensureActive(request);
            if (deadline != null) deadline.beforeIo(request, connection);
            int status = connection.getResponseCode();
            if (deadline != null && deadline.report != null && status >= 200 && status < 300)
                deadline.progress(ReportProgress.Phase.RESPONSE);
            request.trace.stage("model_http_response", "http_status=" + status + ";business_success=false");
            diagnostic(config, secondaryPrompt, prior.size(), "response", status);
            if (status < 200 || status >= 300) throw httpFailure(status);
            String result;
            if (deadline != null) result = readStreamingResponse(config, connection, request, deadline, status, maximumReplyChars, usage);
            else {
                String response = readResponse(connection, status);
                ensureActive(request);
                acceptJsonUsage(usage, config.protocol, response);
                try {
                    validateCompletedJson(config.protocol, response, status);
                    result = parseReply(config.protocol, response);
                }
                catch (ReplyFailure failure) { throw failure; }
                catch (Exception invalid) { throw new ReplyFailure(ReplyFailure.Kind.FORMAT, status, -1); }
            }
            if (preserveReply ? !hasNonBlankReply(result) : result.isEmpty()) {
                throw new ReplyFailure(ReplyFailure.Kind.EMPTY, status, 0);
            }
            if (result.length() > maximumReplyChars) throw new ReplyFailure(ReplyFailure.Kind.OVERLONG, status, result.length());
            publishPartial(request, deadline, result);
            synchronized (requestLock) {
                ensureActive(request);
                Runnable commit = () -> {
                    if (remember && rounds > 0 && epoch == historyEpoch) {
                        if (memory != null) memory.append(savedEpoch, new TestChatMemory.Turn(prompt, document, images, result));
                        else rememberTurn(new HistoryTurn(historyKey, prompt, document, images, result), rounds);
                    }
                };
                // Only the waiting caller can publish an asynchronous turn, after its deadline/cancel check.
                if (request.asynchronous) request.commitHistory = commit;
                else commit.run();
                if (!request.asynchronous && activeRequest == request) activeRequest = null;
            }
            request.trace.stage("model_output_validated", "chars=" + result.length() + ";protocol=" + config.protocol + ";delivery_confirmed=false");
            if (request.ownsTrace && !request.asynchronous) request.trace.finish(DouAiLog.Outcome.SUCCESS, "model_output_validated", "chars=" + result.length() + ";evidence=protocol_completion_and_output_bounds");
            success = true;
            return result;
        } catch (Exception error) {
            if (request.externalCancellation == null) request.trace.error("model_transport", error);
            else request.trace.stage("model_transport", "error_type=" + error.getClass().getSimpleName());
            if (request.ownsTrace) request.trace.finish(error instanceof java.net.SocketTimeoutException ? DouAiLog.Outcome.TIMED_OUT : error instanceof CancellationException ? DouAiLog.Outcome.CANCELLED : DouAiLog.Outcome.FAILED, "model_request_failed", "type=" + error.getClass().getSimpleName());
            diagnostic(config, secondaryPrompt, prior.size(), "failed", 0);
            ensureActive(request);
            throw error;
        } finally {
            if (usage != null) usage.finish(success);
            synchronized (requestLock) {
                if (!request.asynchronous && activeRequest == request) activeRequest = null;
            }
            if (request.asynchronous) releaseAsync(request, true);
            else release(connection, request.input);
        }
    }

    private String readStreamingResponse(AiModelConfig config, HttpURLConnection connection, ActiveRequest request, RequestDeadline deadline,
                                         int status, int maximumReplyChars, ModelUsageStore.Attempt usage) throws Exception {
        deadline.beforeIo(request, connection);
        InputStream input = connection.getInputStream();
        synchronized (requestLock) { request.input = input; }
        deadline.beforeIo(request, connection);
        String contentType = connection.getContentType();
        boolean sse = config.streaming() && contentType != null
                && contentType.toLowerCase(java.util.Locale.ROOT).startsWith("text/event-stream");
        if (config.streaming()) streamDiagnostic(request, deadline, "transport=" + (sse ? "stream" : "json") + " stage=stream_headers status=" + status);
        InputStream guarded = new FilterInputStream(input) {
            @Override public int read() throws IOException {
                deadline.beforeIo(request, connection); int value = in.read();
                deadline.beforeIo(request, connection); return value;
            }
            @Override public int read(byte[] buffer, int offset, int length) throws IOException {
                deadline.beforeIo(request, connection); int read = in.read(buffer, offset, length);
                deadline.beforeIo(request, connection); return read;
            }
        };
        if (sse) {
            try {
                if (deadline.report != null && AiModelConfig.RESPONSES.equals(config.protocol))
                    deadline.report.stream = new ResponsesAnalysisStream.ReportStream();
                ResponsesAnalysisStream.IoGuard guard = new ResponsesAnalysisStream.IoGuard() {
                    @Override public ResponsesAnalysisStream.ReportStream reportStream() {
                        return deadline.report == null ? null : deadline.report.stream;
                    }
                    @Override public void check() throws IOException { deadline.beforeIo(request, connection); }
                    @Override public void generating() {
                        if (deadline.report != null && deadline.report.chars == 0)
                            deadline.progress(ReportProgress.Phase.GENERATING);
                    }
                    @Override public void textReceived(int chars) {
                        if (deadline.report != null && chars > deadline.report.chars) {
                            deadline.report.chars = chars;
                            deadline.progress(ReportProgress.Phase.TEXT);
                        }
                    }
                };
                return ProtocolResponseStream.read(config.protocol, guarded, maximumReplyChars,
                        guard, value -> streamDiagnostic(request, deadline, value),
                        request.onPartial == null ? null : value -> publishPartial(request, deadline, value),
                        frame -> usage.tokens.accept(config.protocol, frame));
            } catch (ResponsesAnalysisStream.Failure failure) {
                ReplyFailure.Kind kind;
                switch (failure.kind) {
                    case INCOMPLETE: kind = ReplyFailure.Kind.INCOMPLETE; break;
                    case EMPTY: kind = ReplyFailure.Kind.EMPTY; break;
                    case OVERLONG: kind = ReplyFailure.Kind.OVERLONG; break;
                    default: kind = ReplyFailure.Kind.FORMAT;
                }
                throw new ReplyFailure(kind, status, failure.chars);
            }
        }
        String response = readBounded(guarded, MAX_RESPONSE_BYTES);
        acceptJsonUsage(usage, config.protocol, response);
        try {
            validateCompletedJson(config.protocol, response, status);
            return parseReply(config.protocol, response);
        }
        catch (ReplyFailure failure) { throw failure; }
        catch (Exception invalid) { throw new ReplyFailure(ReplyFailure.Kind.FORMAT, status, -1); }
    }

    private ModelUsageStore.Attempt beginUsage(AiModelConfig config, ActiveRequest request) throws SocketTimeoutException {
        synchronized (requestLock) {
            ensureActive(request);
            ModelUsageStore.Attempt usage = ModelUsageStore.start(config, request.usageFeature);
            request.usage = usage;
            return usage;
        }
    }

    private static void acceptJsonUsage(ModelUsageStore.Attempt usage, String protocol, String response) {
        try { usage.tokens.accept(protocol, new JSONObject(response)); }
        catch (org.json.JSONException ignored) { /* The normal response parser classifies malformed replies. */ }
    }

    private static String usageFeature(String conversation, String traceFeature) {
        if (conversation.startsWith("comment_ai_recommendations:")) return "comment_ai_recommendations";
        if (conversation.startsWith("comment_ai:")) return "comment_ai";
        if (conversation.startsWith("comment_reply:")) return "comment_reply";
        if (conversation.startsWith("danmaku_reply:")) return "danmaku_reply";
        if (conversation.startsWith("reply:")) return "auto_reply";
        switch (conversation) {
            case "subtitle-question": return "subtitle";
            case "loaded-comment-summary": return "loaded_comments";
            case "local-analytics": return "local_analytics";
            case "voice-name-translations": return "voice_names";
            case "message-contact": return "message_contact";
            case "model-test": return "model_test";
            default:
                if ("auto_comment".equals(traceFeature)) return "auto_comment";
                return conversation.isEmpty() ? "extension" : "manual";
        }
    }

    private static void publishPartial(ActiveRequest request, RequestDeadline deadline, String text)
            throws java.net.SocketTimeoutException {
        if (request.onPartial == null || text.equals(request.lastPartial)) return;
        ensureActive(request);
        if (deadline != null) deadline.remainingMillis();
        request.onPartial.accept(text);
        request.lastPartial = text;
        ensureActive(request);
        if (deadline != null) deadline.remainingMillis();
    }

    private void streamDiagnostic(ActiveRequest request, RequestDeadline deadline, String value) {
        request.trace.stage("model_stream_progress", value + ";elapsed_ms=" + deadline.elapsedMillis());
        try { diagnostics.accept(value + " elapsedMs=" + deadline.elapsedMillis()); }
        catch (RuntimeException ignored) { }
    }

    private void releaseAsync(ActiveRequest request, boolean ioWorker) {
        HttpURLConnection connection;
        InputStream input;
        synchronized (requestLock) {
            connection = request.connection;
            input = request.input;
            if (connection == null && input == null) return;
            if (request.cleanupConnection == connection && request.cleanupInput == input) return;
            try {
                STREAM_CLEANUP.execute(() -> release(connection, input));
                request.cleanupConnection = connection; request.cleanupInput = input;
                return;
            } catch (RejectedExecutionException busy) { /* The I/O worker can make a bounded fallback below. */ }
        }
        // Saturation may occupy a bounded I/O worker, never the user-facing waiting thread.
        if (ioWorker) release(connection, input);
    }

    private static void release(HttpURLConnection connection, InputStream input) {
        try { if (connection != null) connection.disconnect(); }
        catch (RuntimeException ignored) { }
        try { if (input != null) input.close(); }
        catch (Exception ignored) { }
    }

    private void diagnostic(AiModelConfig config, String secondary, int rounds, String stage, int status) {
        try { diagnostics.accept("protocol=" + config.protocol + " primaryChars=" + config.systemPrompt.length()
                + " secondaryChars=" + secondary.length() + " historyRounds=" + rounds
                + " stage=" + stage + " status=" + status); }
        catch (RuntimeException ignored) { }
    }

    private static String withDocument(String prompt, String document) {
        return document.isEmpty() ? prompt : prompt + "\n\n[附件文本]\n" + document;
    }

    private static String historyKey(String conversation, AiModelConfig config) throws Exception {
        String memory = java.util.Base64.getEncoder().encodeToString(java.security.MessageDigest.getInstance("SHA-256")
                .digest(config.systemPrompt.getBytes(StandardCharsets.UTF_8)));
        return (conversation == null ? "" : conversation) + "|" + config.id + "|" + config.provider + "|"
                + config.protocol + "|" + config.apiEndpoint + "|" + config.modelName + "|"
                + memory;
    }

    private static void ensureActive(ActiveRequest request) throws java.net.SocketTimeoutException {
        if (request.cancelled || Thread.currentThread().isInterrupted()
                || (request.externalCancellation != null && request.externalCancellation.get())) throw cancelled();
        if (request.timedOut) throw new java.net.SocketTimeoutException("AI request deadline exceeded");
    }

    private static CancellationException cancelled() { return new CancellationException("请求已取消"); }

    private static final class ActiveRequest {
        final boolean ownsTrace = DouAiLog.current() == null;
        final DouAiLog.Operation trace = AutomationTrace.capture("ai_model", "request");
        final AtomicBoolean externalCancellation;
        volatile boolean cancelled;
        volatile boolean timedOut;
        boolean asynchronous;
        String usageFeature;
        ModelUsageStore.Attempt usage;
        HttpURLConnection connection;
        InputStream input;
        DouyinSearch.Request search;
        FutureTask<String> io;
        HttpURLConnection cleanupConnection;
        InputStream cleanupInput;
        Runnable commitHistory;
        Consumer<String> onPartial;
        String lastPartial;

        ActiveRequest(AtomicBoolean externalCancellation) { this.externalCancellation = externalCancellation; }
    }

    private static final class RequestDeadline {
        private final long started;
        private final long interval;
        private final ReportProgress report;
        private volatile long budget;
        RequestDeadline(long started, int seconds) { this(started, seconds, null); }
        RequestDeadline(long started, int seconds, ReportProgress report) {
            this.started = started;
            this.report = report;
            this.interval = this.budget = TimeUnit.SECONDS.toNanos(seconds);
        }
        RequestDeadline(long started, int seconds, long parentEndNanos) {
            this(started, seconds);
            this.budget = Math.min(interval, Math.max(0, parentEndNanos - started));
        }
        void progress(ReportProgress.Phase phase) {
            long elapsed = System.nanoTime() - started;
            if (elapsed >= budget) return;
            report.phase = phase;
            // Some Responses servers acknowledge creation but publish no intermediate reasoning.
            long maximum = TimeUnit.SECONDS.toNanos(report.maxWaitSeconds);
            long next = phase == ReportProgress.Phase.GENERATING ? maximum : Math.min(maximum, elapsed + interval);
            budget = Math.max(budget, next);
        }
        String await(FutureTask<String> io) throws InterruptedException, ExecutionException, TimeoutException {
            while (true) {
                try { return io.get(remainingNanos(), TimeUnit.NANOSECONDS); }
                catch (TimeoutException expired) {
                    if (report == null || remainingNanos() == 0) throw expired;
                }
            }
        }
        long remainingNanos() { return Math.max(0, budget - (System.nanoTime() - started)); }
        int remainingMillis() throws java.net.SocketTimeoutException {
            long remaining = remainingNanos();
            if (remaining == 0) throw new java.net.SocketTimeoutException("AI request deadline exceeded");
            return (int) Math.min(Integer.MAX_VALUE, (remaining + 999_999L) / 1_000_000L);
        }
        long elapsedMillis() { return TimeUnit.NANOSECONDS.toMillis(Math.max(0, System.nanoTime() - started)); }
        long endNanos() { return started + budget; }
        void beforeIo(ActiveRequest request, HttpURLConnection connection) throws IOException {
            ensureActive(request);
            int remaining = remainingMillis();
            // The provider IPC freezes the socket timeout on connect. The caller enforces the shorter live deadline.
            connection.setReadTimeout(report == null ? remaining : report.maxWaitSeconds * 1000);
        }
    }

    private static long retainedBytes(List<ChatImage> images) {
        long bytes = 0;
        for (ChatImage image : images) bytes += (long) image.base64Data.length() * 2;
        return bytes;
    }

    private void rememberTurn(HistoryTurn turn, int rounds) {
        synchronized (historyImageBudget) {
            ArrayDeque<HistoryTurn> previous = history.computeIfAbsent(turn.historyKey, ignored -> new ArrayDeque<>());
            previous.addLast(turn);
            historyOrder.addLast(turn);
            historyImageBytes += turn.imageBytes;
            while (previous.size() > rounds) discardTurn(previous.peekFirst());
            while (history.size() > 100) {
                ArrayDeque<HistoryTurn> oldest = history.values().iterator().next();
                while (!oldest.isEmpty()) discardTurn(oldest.peekFirst());
            }
            // Enforce the original per-client raw-byte limit before requesting shared retention.
            if (historyImageBytes > MAX_HISTORY_IMAGE_BYTES) discardCommentFrames();
            while (historyImageBytes > MAX_HISTORY_IMAGE_BYTES) {
                HistoryTurn oldestImage = null;
                for (HistoryTurn candidate : historyOrder) {
                    if (candidate.imageBytes > 0) { oldestImage = candidate; break; }
                }
                discardTurn(oldestImage);
            }
            if (turn.imageBytes > 0 && historyOrder.contains(turn)) {
                HistoryImageBudget.Ticket ticket = historyImageBudget.retain(this, turn, retainedBytes(turn.images));
                if (ticket != null) historyImageTickets.put(turn, ticket);
            }
        }
    }

    private void discardTurn(HistoryTurn turn) {
        if (turn == null || !historyOrder.remove(turn)) return;
        ArrayDeque<HistoryTurn> previous = history.get(turn.historyKey);
        if (previous != null) {
            previous.remove(turn);
            if (previous.isEmpty()) history.remove(turn.historyKey);
        }
        historyImageBytes -= turn.imageBytes;
        historyImageBudget.release(historyImageTickets.remove(turn));
    }

    /** The shared budget owns the history monitor, not another client's transport/request lock. */
    void discardBudgetedTurn(Object turn) {
        synchronized (historyImageBudget) {
            if (turn == commentFrames) discardCommentFrames();
            else if (turn instanceof HistoryTurn) discardTurn((HistoryTurn) turn);
        }
    }

    private static final class HistoryTurn {
        final String historyKey;
        final String prompt;
        final List<ChatImage> images;
        final String answer;
        final String document;
        final int imageBytes;
        final int commentRank;

        HistoryTurn(String historyKey, String prompt, List<ChatImage> images, String answer) {
            this(historyKey, prompt, "", images, answer);
        }

        HistoryTurn(String historyKey, String prompt, String document, List<ChatImage> images, String answer) {
            this(historyKey, prompt, document, images, answer, 0);
        }

        HistoryTurn(String historyKey, String prompt, String document, List<ChatImage> images, String answer, int commentRank) {
            this.commentRank = commentRank;
            this.historyKey = historyKey;
            this.prompt = prompt;
            this.images = Collections.unmodifiableList(new ArrayList<>(images));
            this.answer = answer;
            this.document = document;
            int bytes = 0;
            for (ChatImage image : images) bytes += image.sizeBytes();
            this.imageBytes = bytes;
        }
    }

    private static JSONObject requestBody(AiModelConfig config, List<HistoryTurn> prior, String prompt,
                                          List<ChatImage> images, String secondaryPrompt) throws Exception {
        String systemPrompt = config.systemPrompt;
        String currentPrompt = taskPrompt(prompt, secondaryPrompt);
        JSONObject body = new JSONObject().put("model", config.modelName);
        JSONObject parameters = config.parameters();
        java.util.Iterator<String> parameterKeys = parameters.keys();
        while (parameterKeys.hasNext()) {
            String key = parameterKeys.next();
            body.put(key, parameters.get(key));
        }
        switch (config.protocol) {
            case AiModelConfig.CHAT: {
                JSONArray messages = new JSONArray();
                if (!systemPrompt.isEmpty()) messages.put(new JSONObject()
                        .put("role", "system").put("content", systemPrompt));
                appendHistory(messages, prior, config.protocol);
                messages.put(userMessage(config.protocol, currentPrompt, images));
                body.put("messages", messages).put("stream", config.streaming());
                if (config.streaming() && !body.has("stream_options")
                        && "api.openai.com".equalsIgnoreCase(AiModelConfig.validateAddress(config.apiEndpoint, config.allowInsecureHttp).getHost())) {
                    body.put("stream_options", new JSONObject().put("include_usage", true));
                }
                if (config.temperatureEnabled) body.put("temperature", config.temperature);
                if (config.topPEnabled) body.put("top_p", config.topP);
                if (config.maxTokensEnabled) body.put("max_tokens", config.maxTokens);
                break;
            }
            case AiModelConfig.RESPONSES: {
                JSONArray input = new JSONArray();
                appendHistory(input, prior, config.protocol);
                input.put(userMessage(config.protocol, currentPrompt, images));
                body.put("input", input).put("stream", config.streaming()).put("store", false);
                if (!systemPrompt.isEmpty()) body.put("instructions", systemPrompt);
                if (config.temperatureEnabled) body.put("temperature", config.temperature);
                if (config.topPEnabled) body.put("top_p", config.topP);
                if (config.maxTokensEnabled) body.put("max_output_tokens", config.maxTokens);
                break;
            }
            case AiModelConfig.ANTHROPIC: {
                JSONArray messages = new JSONArray();
                appendHistory(messages, prior, config.protocol);
                messages.put(userMessage(config.protocol, currentPrompt, images));
                body.put("messages", messages).put("max_tokens",
                        config.maxTokensEnabled ? config.maxTokens : 1024).put("stream", config.streaming());
                if (!systemPrompt.isEmpty()) body.put("system", systemPrompt);
                if (config.temperatureEnabled) body.put("temperature", config.temperature);
                if (config.topPEnabled) body.put("top_p", config.topP);
                break;
            }
            case AiModelConfig.GEMINI: {
                JSONArray contents = new JSONArray();
                appendHistory(contents, prior, config.protocol);
                contents.put(userMessage(config.protocol, currentPrompt, images));
                body.remove("model");
                body.put("contents", contents);
                if (!systemPrompt.isEmpty()) body.put("systemInstruction",
                        new JSONObject().put("parts", new JSONArray()
                                .put(new JSONObject().put("text", systemPrompt))));
                JSONObject generation = body.optJSONObject("generationConfig");
                if (generation == null) {
                    if (body.has("generationConfig") && (config.temperatureEnabled || config.topPEnabled
                            || config.maxTokensEnabled || config.hasReasoningEffort()))
                        throw new IllegalArgumentException("自定义参数 generationConfig 必须是 JSON 对象");
                    generation = new JSONObject();
                }
                if (config.temperatureEnabled) generation.put("temperature", config.temperature);
                if (config.topPEnabled) generation.put("topP", config.topP);
                if (config.maxTokensEnabled) generation.put("maxOutputTokens", config.maxTokens);
                if (generation.length() > 0) body.put("generationConfig", generation);
                break;
            }
            default: throw new IllegalArgumentException("不支持的接口协议");
        }
        applyReasoningEffort(config, body);
        return body;
    }

    /** Send native effort values; model support is decided by its service, without probing or fallback. */
    private static void applyReasoningEffort(AiModelConfig config, JSONObject body) throws Exception {
        if (!config.hasReasoningEffort()) return;
        switch (config.protocol) {
            case AiModelConfig.CHAT:
                body.put("reasoning_effort", config.reasoningEffort);
                break;
            case AiModelConfig.RESPONSES:
                objectField(body, "reasoning").put("effort", config.reasoningEffort);
                break;
            case AiModelConfig.ANTHROPIC:
                objectField(body, "output_config").put("effort", config.reasoningEffort);
                break;
            case AiModelConfig.GEMINI:
                objectField(objectField(body, "generationConfig"), "thinkingConfig")
                        .put("thinkingLevel", config.reasoningEffort);
                break;
            default: throw new IllegalArgumentException("不支持的接口协议");
        }
    }

    private static JSONObject objectField(JSONObject parent, String key) throws Exception {
        if (parent.has(key)) {
            JSONObject value = parent.optJSONObject(key);
            if (value == null) throw new IllegalArgumentException("自定义参数 " + key + " 必须是 JSON 对象");
            return value;
        }
        JSONObject value = new JSONObject();
        parent.put(key, value);
        return value;
    }

    private static String taskPrompt(String prompt, String secondary) {
        if (secondary.trim().isEmpty()) return prompt;
        return "【本次任务要求】\n" + secondary + "\n\n【本次输入】\n" + prompt;
    }

    private static void appendHistory(JSONArray target, List<HistoryTurn> history, String protocol) throws Exception {
        for (HistoryTurn turn : history) {
            target.put(userMessage(protocol, withDocument(turn.prompt, turn.document), turn.images));
            JSONObject answer = new JSONObject();
            if (AiModelConfig.GEMINI.equals(protocol)) {
                answer.put("role", "model").put("parts", new JSONArray()
                        .put(new JSONObject().put("text", turn.answer)));
            } else answer.put("role", "assistant").put("content", turn.answer);
            target.put(answer);
        }
    }

    private static JSONObject userMessage(String protocol, String prompt, List<ChatImage> images) throws Exception {
        JSONObject message = new JSONObject().put("role", "user");
        boolean gemini = AiModelConfig.GEMINI.equals(protocol);
        if (!gemini && images.isEmpty()) return message.put("content", prompt);
        JSONArray parts = new JSONArray();
        if (!prompt.trim().isEmpty() || images.isEmpty()) {
            JSONObject text = new JSONObject().put("text", prompt);
            if (!gemini) text.put("type", AiModelConfig.RESPONSES.equals(protocol) ? "input_text" : "text");
            parts.put(text);
        }
        for (ChatImage image : images) {
            switch (protocol) {
                case AiModelConfig.CHAT:
                    parts.put(new JSONObject().put("type", "image_url").put("image_url",
                            new JSONObject().put("url", image.dataUrl())));
                    break;
                case AiModelConfig.RESPONSES:
                    parts.put(new JSONObject().put("type", "input_image").put("image_url", image.dataUrl()));
                    break;
                case AiModelConfig.ANTHROPIC:
                    parts.put(new JSONObject().put("type", "image").put("source", new JSONObject()
                            .put("type", "base64").put("media_type", image.mimeType).put("data", image.base64Data)));
                    break;
                case AiModelConfig.GEMINI:
                    parts.put(new JSONObject().put("inline_data", new JSONObject()
                            .put("mime_type", image.mimeType).put("data", image.base64Data)));
                    break;
                default: throw new IllegalArgumentException("不支持的接口协议");
            }
        }
        return message.put(gemini ? "parts" : "content", parts);
    }

    private String parseReply(String protocol, String json) throws Exception {
        JSONObject response = new JSONObject(json);
        String text = switch (protocol) {
            case AiModelConfig.CHAT -> response.getJSONArray("choices").getJSONObject(0)
                    .getJSONObject("message").getString("content");
            case AiModelConfig.RESPONSES -> {
                String direct = response.optString("output_text", "");
                if (preserveReply ? hasNonBlankReply(direct) : !direct.trim().isEmpty()) yield direct;
                StringBuilder output = new StringBuilder();
                JSONArray items = response.optJSONArray("output");
                if (items != null) for (int i = 0; i < items.length(); i++) {
                    JSONArray blocks = items.optJSONObject(i) == null ? null : items.optJSONObject(i).optJSONArray("content");
                    if (blocks == null) continue;
                    for (int j = 0; j < blocks.length(); j++) {
                        JSONObject block = blocks.optJSONObject(j);
                        if (block != null && ("output_text".equals(block.optString("type"))
                                || "text".equals(block.optString("type")))) output.append(block.optString("text"));
                    }
                }
                yield output.toString();
            }
            case AiModelConfig.ANTHROPIC -> {
                JSONArray content = response.getJSONArray("content");
                StringBuilder output = new StringBuilder();
                for (int i = 0; i < content.length(); i++) {
                    JSONObject block = content.optJSONObject(i);
                    if (block != null && "text".equals(block.optString("type"))) output.append(block.optString("text"));
                }
                yield output.toString();
            }
            case AiModelConfig.GEMINI -> {
                JSONArray parts = response.getJSONArray("candidates").getJSONObject(0).getJSONObject("content")
                        .getJSONArray("parts");
                StringBuilder answer = new StringBuilder();
                for (int index = 0; index < parts.length(); index++) {
                    JSONObject part = parts.optJSONObject(index);
                    if (part != null && !part.optBoolean("thought", false) && part.opt("text") instanceof String)
                        answer.append(part.getString("text"));
                }
                yield answer.toString();
            }
            default -> throw new IllegalArgumentException("不支持的接口协议");
        };
        return preserveReply ? text : text.trim();
    }

    static boolean hasNonBlankReply(String text) {
        return text.codePoints().anyMatch(c -> c > ' ' && !Character.isWhitespace(c) && !Character.isSpaceChar(c));
    }

    /** A relay may answer a streaming request with JSON on that same connection, never a second POST. */
    private static void validateCompletedJson(String protocol, String json, int status) throws Exception {
        JSONObject envelope = new JSONObject(json);
        if (envelope.has("error") && !envelope.isNull("error"))
            throw new ReplyFailure(ReplyFailure.Kind.INCOMPLETE, status, -1);
        boolean incomplete = false;
        switch (protocol) {
            case AiModelConfig.RESPONSES:
                incomplete |= envelope.has("status") && !"completed".equals(envelope.opt("status"));
                break;
            case AiModelConfig.CHAT: {
                JSONObject choice = envelope.getJSONArray("choices").getJSONObject(0);
                incomplete |= choice.has("finish_reason") && !"stop".equals(choice.opt("finish_reason"));
                break;
            }
            case AiModelConfig.ANTHROPIC:
                incomplete |= envelope.has("stop_reason") && !"end_turn".equals(envelope.opt("stop_reason"))
                        && !"stop_sequence".equals(envelope.opt("stop_reason"));
                break;
            case AiModelConfig.GEMINI: {
                JSONObject feedback = envelope.optJSONObject("promptFeedback");
                incomplete |= feedback != null && feedback.has("blockReason") && !feedback.isNull("blockReason");
                JSONObject candidate = envelope.getJSONArray("candidates").getJSONObject(0);
                incomplete |= candidate.has("finishReason") && !"STOP".equals(candidate.opt("finishReason"));
                break;
            }
            default: throw new IllegalArgumentException("不支持的接口协议");
        }
        if (incomplete) throw new ReplyFailure(ReplyFailure.Kind.INCOMPLETE, status, -1);
    }

    private static List<String> parseModelIds(String protocol, String json) throws Exception {
        JSONObject response = new JSONObject(json);
        JSONArray items = AiModelConfig.GEMINI.equals(protocol)
                ? response.optJSONArray("models") : response.optJSONArray("data");
        if (items == null) items = response.optJSONArray("models");
        if (items == null) throw new IllegalStateException("模型列表格式无法识别");
        java.util.TreeSet<String> sorted = new java.util.TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        for (int i = 0; i < items.length(); i++) {
            JSONObject item = items.optJSONObject(i);
            if (item == null) continue;
            if (AiModelConfig.GEMINI.equals(protocol)) {
                JSONArray supported = item.optJSONArray("supportedGenerationMethods");
                if (supported != null && !contains(supported, "generateContent")) continue;
            }
            String id = AiModelConfig.GEMINI.equals(protocol)
                    ? item.optString("name", "") : item.optString("id", item.optString("name", ""));
            if (id.startsWith("models/")) id = id.substring("models/".length());
            if (!id.isEmpty() && id.length() <= 256) sorted.add(id);
        }
        return Collections.unmodifiableList(new ArrayList<>(sorted));
    }

    private static boolean contains(JSONArray values, String expected) {
        for (int i = 0; i < values.length(); i++) if (expected.equals(values.optString(i))) return true;
        return false;
    }

    private static void configure(HttpURLConnection connection, AiModelConfig config) {
        int timeout = config.timeoutSeconds * 1000;
        connection.setConnectTimeout(timeout);
        connection.setReadTimeout(timeout);
        connection.setInstanceFollowRedirects(false);
    }

    private static void setAuthentication(HttpURLConnection connection, AiModelConfig config,
                                          String requestUrl) throws Exception {
        for (Map.Entry<String, String> header : config.headers().entrySet()) {
            connection.setRequestProperty(header.getKey(), header.getValue());
        }
        if (config.apiKey.isEmpty()) return;
        switch (config.protocol) {
            case AiModelConfig.ANTHROPIC:
                connection.setRequestProperty("x-api-key", config.apiKey);
                connection.setRequestProperty("anthropic-version", "2023-06-01");
                break;
            case AiModelConfig.GEMINI:
                connection.setRequestProperty("x-goog-api-key", config.apiKey);
                break;
            default:
                connection.setRequestProperty("Authorization", "Bearer " + config.apiKey);
        }
    }

    private static String readResponse(HttpURLConnection connection, int status) throws Exception {
        InputStream stream = status >= 400 ? connection.getErrorStream() : connection.getInputStream();
        if (stream == null) return "";
        try (InputStream input = stream) { return readBounded(input, MAX_RESPONSE_BYTES); }
    }

    private static ReplyFailure httpFailure(int status) {
        return new ReplyFailure(ReplyFailure.Kind.HTTP, status, -1);
    }

    public static String readBounded(InputStream input, int maximumBytes) throws Exception {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int read;
        while ((read = input.read(buffer)) != -1) {
            if (output.size() + read > maximumBytes) throw new ReplyFailure(ReplyFailure.Kind.OVERLONG, 0, -1);
            output.write(buffer, 0, read);
        }
        return output.toString(StandardCharsets.UTF_8.name());
    }

    private static String appendSuffix(String base, String suffix) {
        String clean = base.replaceAll("/+$", "");
        return clean.endsWith("/" + suffix) || clean.equals(suffix) ? clean : clean + "/" + suffix;
    }

    private static String stripOperation(String endpoint, String protocol) {
        String base = endpoint.replaceAll("/+$", "");
        if (AiModelConfig.GEMINI.equals(protocol))
            base = base.replaceFirst("/models/[^/]+:(?:streamGenerateContent|generateContent)(?:\\?alt=sse)?$", "");
        String[] endings;
        switch (protocol) {
            case AiModelConfig.CHAT: endings = new String[]{"/chat/completions"}; break;
            case AiModelConfig.RESPONSES: endings = new String[]{"/responses"}; break;
            case AiModelConfig.ANTHROPIC: endings = new String[]{"/messages"}; break;
            case AiModelConfig.GEMINI: endings = new String[]{"/generateContent", "/models"}; break;
            default: endings = new String[0];
        }
        for (String ending : endings) {
            if (base.endsWith(ending)) return base.substring(0, base.length() - ending.length());
        }
        return base;
    }

    private static String encodePath(String value) {
        try { return URLEncoder.encode(value, "UTF-8").replace("+", "%20"); }
        catch (java.io.UnsupportedEncodingException impossible) { throw new AssertionError(impossible); }
    }
}
