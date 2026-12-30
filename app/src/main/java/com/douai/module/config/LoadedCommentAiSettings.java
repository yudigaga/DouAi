package com.douai.module.config;

/** The selected model and task-specific instructions for one loaded-comment preview. */
public final class LoadedCommentAiSettings {
    public static final String MODEL_ID = "loaded_comment_model_id";
    public static final String SUMMARY_PROMPT = "loaded_comment_summary_prompt";
    public static final String QUESTION_PROMPT = "loaded_comment_question_prompt";

    private final SettingsStore store;
    private final String catalog, binding, promptKey;
    public final AiModelSettings models;
    public final String prompt, profileName;

    public LoadedCommentAiSettings(SettingsStore store, boolean question) {
        this.store = store;
        promptKey = question ? QUESTION_PROMPT : SUMMARY_PROMPT;
        binding = store.getString(MODEL_ID, "");
        catalog = store.getString(AiModelSettings.KEY, "");
        prompt = store.getString(promptKey, "");
        models = resolve(catalog);
        profileName = models.selected().name;
    }

    private AiModelSettings resolve(String raw) {
        AiModelSettings settings = AiModelSettings.parse(raw);
        return binding.isEmpty() ? settings : settings.activate(binding);
    }

    public boolean current() {
        if (!binding.equals(store.getString(MODEL_ID, "")) || !prompt.equals(store.getString(promptKey, ""))) return false;
        String latest = store.getString(AiModelSettings.KEY, "");
        if (catalog.equals(latest)) return true;
        // A different feature can switch the global default while this preview uses its own profile.
        try { return models.selected().toJson().toString().equals(resolve(latest).selected().toJson().toString()); }
        catch (IllegalArgumentException | IllegalStateException unavailable) { return false; }
    }
}
