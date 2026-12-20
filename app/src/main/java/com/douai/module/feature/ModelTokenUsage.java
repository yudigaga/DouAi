package com.douai.module.feature;

import com.douai.module.config.AiModelConfig;
import org.json.JSONObject;

/** Keeps the latest cumulative values for one model request. */
final class ModelTokenUsage {
    private long input = -1;
    private long output = -1;
    private long geminiCandidates = -1;
    private long geminiThoughts = -1;

    synchronized void accept(String protocol, JSONObject frame) {
        if (frame == null) return;
        switch (protocol) {
            case AiModelConfig.CHAT:
                read(frame.optJSONObject("usage"), "prompt_tokens", "completion_tokens");
                break;
            case AiModelConfig.RESPONSES:
                JSONObject response = frame.optJSONObject("response");
                read((response == null ? frame : response).optJSONObject("usage"), "input_tokens", "output_tokens");
                break;
            case AiModelConfig.ANTHROPIC:
                JSONObject message = frame.optJSONObject("message");
                read((message == null ? frame : message).optJSONObject("usage"), "input_tokens", "output_tokens");
                break;
            case AiModelConfig.GEMINI:
                JSONObject metadata = frame.optJSONObject("usageMetadata");
                if (metadata == null) break;
                long prompt = count(metadata, "promptTokenCount");
                long candidates = count(metadata, "candidatesTokenCount");
                long thoughts = count(metadata, "thoughtsTokenCount");
                if (prompt >= 0) input = prompt;
                if (candidates >= 0) geminiCandidates = candidates;
                if (thoughts >= 0) geminiThoughts = thoughts;
                if (geminiCandidates >= 0 || geminiThoughts >= 0)
                    output = Math.max(0, geminiCandidates) + Math.max(0, geminiThoughts);
                break;
            default:
                break;
        }
    }

    private void read(JSONObject usage, String inputKey, String outputKey) {
        long nextInput = count(usage, inputKey);
        long nextOutput = count(usage, outputKey);
        if (nextInput >= 0) input = nextInput;
        if (nextOutput >= 0) output = nextOutput;
    }

    private static long count(JSONObject object, String key) {
        if (object == null) return -1;
        Object raw = object.opt(key);
        if (!(raw instanceof Integer || raw instanceof Long)) return -1;
        long count = ((Number) raw).longValue();
        return count < 0 || count > Integer.MAX_VALUE ? -1 : count;
    }

    synchronized Counts snapshot() { return new Counts(input, output); }

    record Counts(long input, long output) { }
}
