package com.douai.module.config;

import org.junit.Test;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

import static com.douai.module.config.ConfigurationCatalog.Feature.*;
import static org.junit.Assert.*;

public final class ConfigurationCatalogTest {
    @Test public void shareRemindersAreLocalAndIndependentOfMessagingAndAnalytics() {
        assertFalse(new LocalOptions(Map.of()).enabled(LocalOptions.SHARE_REMINDER));
        assertFalse(ConfigurationCatalog.settings().get(LocalOptions.SHARE_REMINDER).transferable());
        assertConsumers(LocalOptions.SHARE_REMINDER, EnumSet.of(SHARE_REMINDER));
    }

    @Test public void updateAdmissionChangesOnlyItsOwnConsumer() {
        assertConsumers(HotUpdatePolicy.KEY, EnumSet.of(HOT_UPDATE));
        assertEquals("string", ConfigurationCatalog.transferableTypes().get(HotUpdatePolicy.KEY));
        ConfigurationChanges change = ConfigurationChanges.between(Map.of(), Map.of(HotUpdatePolicy.KEY, "block"));
        assertTrue(change.affects(HOT_UPDATE));
        assertFalse(change.affects(HOST_BEHAVIOR));
        assertFalse(change.affects(FEED_UI));
    }

    @Test public void nativeDoubleTapSwitchOnlyRefreshesItsGate() {
        String key = "disable_double_tap_like";
        assertConsumers(key, EnumSet.of(HOST_BEHAVIOR));
        ConfigurationChanges changed = ConfigurationChanges.between(Map.of(key, true), Map.of(key, false));
        assertFalse(changed.affects(GESTURE));
        assertTrue(changed.affects(HOST_BEHAVIOR));
    }

    @Test public void videoCropSettingsTransferAndRefreshHostBehaviorOnly() {
        for (String direction : new String[]{"portrait", "landscape"}) {
            String mode = "video_crop_" + direction + "_mode";
            assertEquals("string", ConfigKeys.TYPES.get(mode));
            assertEquals("auto", ConfigurationCatalog.settings().get(mode).defaultValue);
            assertConsumers(mode, EnumSet.of(HOST_BEHAVIOR));
            assertTrue(ConfigurationChanges.between(Map.of(mode, "off"), Map.of(mode, "12.5"))
                    .affects(HOST_BEHAVIOR));
            assertThrows(IllegalArgumentException.class, () -> ConfigKeys.validate(mode, "20"));
        }
    }

    @Test public void minimumLikesGraceDefaultsOffAndOnlyRefreshesFeedFiltering() {
        String key = LocalOptions.MINIMUM_LIKES_GRACE_HOURS;
        assertEquals("string", ConfigKeys.TYPES.get(key));
        assertEquals("0", ConfigurationCatalog.settings().get(key).defaultValue);
        assertConsumers(key, EnumSet.of(FEED_FILTER));
        assertEquals(0, new LocalOptions(Map.of()).minimumLikesGraceHours());
        for (String hours : new String[]{"0", "6", "24"}) {
            ConfigKeys.validate(key, hours);
            assertEquals(Integer.parseInt(hours), new LocalOptions(Map.of(key, hours)).minimumLikesGraceHours());
        }
        for (Object invalid : new Object[]{6, true, "06", "-1", "12", "24 "}) {
            assertThrows(IllegalArgumentException.class, () -> ConfigKeys.validate(key, invalid));
            assertEquals(0, new LocalOptions(Map.of(key, invalid)).minimumLikesGraceHours());
        }
    }

    @Test public void expansionAutomaticSettingsDefaultOffAndRefreshOnlyTheirOwners() {
        assertEquals(false,ConfigurationCatalog.settings().get("temporary_feed_rules_enabled").defaultValue);
        assertEquals(false,ConfigurationCatalog.settings().get("author_speed_enabled").defaultValue);
        assertEquals("off",ConfigurationCatalog.settings().get("resume_playback_mode").defaultValue);
        assertConsumers("temporary_feed_rules_enabled",EnumSet.of(FEED_FILTER));
        assertConsumers("author_speed_enabled",EnumSet.of(PLAYBACK,GESTURE));
        assertConsumers("resume_playback_mode",EnumSet.of(GESTURE));
    }
    @Test public void readingFlagsAreOffAndRefreshOnlyTheirOwners() {
        for (String key : new String[]{"loaded_comment_search_enabled", "comment_transcript_enabled"}) {
            assertEquals(false, ConfigurationCatalog.settings().get(key).defaultValue);
            assertConsumers(key, EnumSet.of(COMMENT_TOOLS));
        }
        assertEquals(false, ConfigurationCatalog.settings().get("hide_seen_works").defaultValue);
        assertEquals("3", ConfigurationCatalog.settings().get("seen_work_days").defaultValue);
        assertConsumers("hide_seen_works", EnumSet.of(FEED_FILTER));
        assertConsumers("seen_work_days", EnumSet.of(FEED_FILTER));
    }
    @Test public void fishSettingsTransferIndependentlyAndReuseTheSharedSpeechRefreshContract() {
        for (String key : FishSpeechSettings.KEYS) {
            if (FishSpeechSettings.REFERENCE_SAMPLES.equals(key)) assertFalse(ConfigKeys.TYPES.containsKey(key));
            else assertEquals("string", ConfigKeys.TYPES.get(key));
            assertConsumers(key, EnumSet.of(REPLY, COMMENT_AUTOMATION, COMMENT_REPLY,
                    AUTOMATION_DISPATCH, DIRECT_MESSAGE_SPEECH, NATIVE_COMMENT_SPEECH));
        }
        for (String cache : new String[]{FishSpeechSettings.VOICE_SAMPLE, FishSpeechSettings.MODEL_SAMPLE,
                FishSpeechSettings.MODEL_SOURCE}) assertFalse(ConfigKeys.TYPES.containsKey(cache));
    }

    @Test public void breezeSettingsTransferAndRefreshSpeechConsumersWithoutExportingRuntimeCatalogs() {
        for (String key : BreezeSpeechSettings.KEYS) {
            assertEquals("string", ConfigKeys.TYPES.get(key));
            assertConsumers(key, EnumSet.of(REPLY, COMMENT_AUTOMATION, COMMENT_REPLY,
                    AUTOMATION_DISPATCH, DIRECT_MESSAGE_SPEECH, NATIVE_COMMENT_SPEECH));
        }
        for (String runtime : new String[]{BreezeSpeechSettings.VOICE_SAMPLE, BreezeSpeechSettings.MODEL_SAMPLE,
                BreezeSpeechSettings.MODEL_SOURCE}) assertFalse(ConfigKeys.TYPES.containsKey(runtime));
    }

    @Test public void explicitAnalysisSettingsTransferWithoutRestartingAutomaticFeatures() {
        for (String key : new String[]{AnalyticsAiSettings.MODEL_ID, AnalyticsAiSettings.SECONDARY_PROMPT,
                LoadedCommentAiSettings.MODEL_ID, LoadedCommentAiSettings.SUMMARY_PROMPT, LoadedCommentAiSettings.QUESTION_PROMPT}) {
            assertEquals("string", ConfigKeys.TYPES.get(key));
            assertEquals("", ConfigurationCatalog.settings().get(key).defaultValue);
            assertConsumers(key, Collections.emptySet());
            ConfigurationChanges changed = ConfigurationChanges.between(Collections.emptyMap(), Map.of(key, "selected"));
            for (ConfigurationCatalog.Feature feature : ConfigurationCatalog.Feature.values()) {
                assertFalse(key + " must not restart " + feature, changed.affects(feature));
            }
        }
    }

    @Test public void automationModelBindingsTransferWithGlobalDefaultsAndRefreshOnlyTheirConsumers() {
        for (String key : new String[]{AiModelSettings.REPLY_MODEL_ID, AiModelSettings.COMMENT_MODEL_ID}) {
            assertEquals("string", ConfigKeys.TYPES.get(key));
            assertEquals("", ConfigurationCatalog.settings().get(key).defaultValue);
        }
        assertConsumers(AiModelSettings.REPLY_MODEL_ID, EnumSet.of(REPLY, COMMENT_REPLY, AUTOMATION_DISPATCH));
        assertConsumers(AiModelSettings.COMMENT_MODEL_ID, EnumSet.of(COMMENT_AUTOMATION, AUTOMATION_DISPATCH));
        ConfigurationChanges removed = ConfigurationChanges.between(
                Map.of(AiModelSettings.REPLY_MODEL_ID, "profile"), Collections.emptyMap());
        assertTrue(removed.affects(REPLY));
        assertTrue(removed.affects(COMMENT_REPLY));
        assertFalse(removed.affects(COMMENT_AUTOMATION));
    }

    @Test public void cardFiltersTransferWithFalseDefaultsAndOnlyRefreshFeedFiltering() {
        for (String key : new String[]{"hide_product_cards", "hide_hotspot_rank_cards"}) {
            assertEquals("boolean", ConfigKeys.TYPES.get(key));
            assertEquals(false, ConfigurationCatalog.settings().get(key).defaultValue);
            assertConsumers(key, EnumSet.of(FEED_FILTER));
            ConfigurationChanges removed = ConfigurationChanges.between(Map.of(key, true), Collections.emptyMap());
            assertTrue(removed.affects(FEED_FILTER));
        }
    }

    @Test public void globalHashLongPressRefreshesOnlyTheTwoManualSpeechAdapters() {
        assertEquals("boolean", ConfigKeys.TYPES.get(LocalOptions.HASH_LONG_PRESS_VOICE));
        assertEquals(false, ConfigurationCatalog.settings().get(LocalOptions.HASH_LONG_PRESS_VOICE).defaultValue);
        assertConsumers(LocalOptions.HASH_LONG_PRESS_VOICE, EnumSet.of(DIRECT_MESSAGE_SPEECH, NATIVE_COMMENT_SPEECH));
    }
    @Test public void debugModeTransfersWithFalseDefaultAndDoesNotRestartAutomation() {
        assertEquals("boolean", ConfigKeys.TYPES.get(LocalOptions.DEBUG_LOGGING));
        assertEquals(false, ConfigurationCatalog.settings().get(LocalOptions.DEBUG_LOGGING).defaultValue);
        assertConsumers(LocalOptions.DEBUG_LOGGING, EnumSet.of(DIAGNOSTICS));
    }
    @Test public void highestVideoQualityTransfersWithFalseDefaultAndDoesNotRefreshPlaybackSpeed() {
        String key = LocalOptions.LOCK_HIGHEST_VIDEO_QUALITY;
        assertEquals("boolean", ConfigKeys.TYPES.get(key));
        assertEquals(false, ConfigurationCatalog.settings().get(key).defaultValue);
        assertConsumers(key, EnumSet.of(VIDEO_QUALITY));
        ConfigurationChanges removed = ConfigurationChanges.between(Map.of(key, true), Collections.emptyMap());
        for (ConfigurationCatalog.Feature feature : ConfigurationCatalog.Feature.values()) {
            assertEquals("quality removal must only notify its own consumer: " + feature,
                    feature == VIDEO_QUALITY, removed.affects(feature));
        }
    }
    @Test public void moduleOnlySpeedTransfersWithFalseDefaultAndRefreshesItsThreeConsumers() {
        assertEquals("boolean", ConfigKeys.TYPES.get(LocalOptions.MODULE_ONLY_SPEED));
        assertEquals(false, ConfigurationCatalog.settings().get(LocalOptions.MODULE_ONLY_SPEED).defaultValue);
        assertConsumers(LocalOptions.MODULE_ONLY_SPEED, EnumSet.of(PLAYBACK, GESTURE, HOST_BEHAVIOR));
        ConfigurationChanges removed = ConfigurationChanges.between(
                Map.of(LocalOptions.MODULE_ONLY_SPEED, true), Collections.emptyMap());
        assertTrue(removed.affects(PLAYBACK));
        assertTrue(removed.affects(GESTURE));
        assertTrue(removed.affects(HOST_BEHAVIOR));
    }
    @Test public void miniMaxTransportAndMixKeysParticipateInBackupAndSharedSpeechRefresh() {
        for (String key : new String[]{MiniMaxSpeechOptions.OUTPUT_FORMAT, MiniMaxSpeechOptions.TIMBRE_WEIGHTS}) {
            assertEquals("string", ConfigKeys.TYPES.get(key));
            assertConsumers(key, EnumSet.of(REPLY, COMMENT_AUTOMATION, COMMENT_REPLY,
                    AUTOMATION_DISPATCH, DIRECT_MESSAGE_SPEECH, NATIVE_COMMENT_SPEECH));
        }
    }

    @Test public void transferSchemaKeepsLegacySettingsButExcludesCommandsAndRuntimeData() {
        assertEquals("boolean", ConfigKeys.TYPES.get(LocalOptions.COMMENT_REPLY_ENABLED));
        assertEquals("boolean", ConfigKeys.TYPES.get(LocalOptions.DANMAKU_REPLY_ENABLED));
        assertEquals(false, ConfigurationCatalog.settings().get(LocalOptions.DANMAKU_REPLY_ENABLED).defaultValue);
        assertEquals("string", ConfigKeys.TYPES.get("comment_reply_prompt"));
        assertEquals("string", ConfigKeys.TYPES.get("long_press_left"));
        assertEquals("string", ConfigKeys.TYPES.get("long_press_top_left"));
        assertEquals("int", ConfigKeys.TYPES.get("minimum_duration_seconds"));
        for (String command : new String[]{"streak_reset_token", "streak_retry_unknown_token",
                "relation_lists_refresh_token", "consent_accepted", "submission_ledger"}) {
            assertFalse(command, ConfigKeys.TYPES.containsKey(command));
        }
        ConfigurationCatalog.Setting reset = ConfigurationCatalog.settings().get("streak_reset_token");
        assertFalse(reset.transferable());
        assertTrue(reset.consumers.contains(REPLY));
        assertTrue(reset.consumers.contains(COMMENT_REPLY));
        assertThrows(UnsupportedOperationException.class, () -> reset.consumers.clear());
        assertThrows(UnsupportedOperationException.class, () -> ConfigurationCatalog.settings().clear());
    }

    @Test public void sharedSettingsRefreshTheirConsumersWithoutTouchingPlayerOrFeedUi() {
        assertConsumers("ai_model_settings_v2", EnumSet.of(REPLY, COMMENT_AUTOMATION, COMMENT_REPLY,
                AUTOMATION_DISPATCH, MANUAL_AI));
        assertConsumers("tts_future_option", EnumSet.of(REPLY, COMMENT_AUTOMATION, COMMENT_REPLY,
                AUTOMATION_DISPATCH, DIRECT_MESSAGE_SPEECH, NATIVE_COMMENT_SPEECH));
        assertConsumers(LocalOptions.COMMENT_REPLY_ENABLED, EnumSet.of(COMMENT_REPLY, AUTOMATION_DISPATCH));
        assertConsumers(LocalOptions.DANMAKU_REPLY_ENABLED, EnumSet.of(COMMENT_REPLY, AUTOMATION_DISPATCH));
        assertConsumers("comment_prompt", EnumSet.of(COMMENT_AUTOMATION, AUTOMATION_DISPATCH));
        assertConsumers("reply_prompt", EnumSet.of(REPLY, COMMENT_REPLY, AUTOMATION_DISPATCH));
    }

    @Test public void catalogMarkerOnlyRefreshesEverySpeechConsumerWhenSampleIsUnchanged() {
        String[][] catalogs = {
                {"tts_voice_sample", "voice_catalog_third_party_query_v1"},
                {"tts_minimax_voice_sample", "voice_catalog_minimax_query_v1"},
                {"tts_breeze_voice_sample", "voice_catalog_breeze_query_v1"},
                {"tts_fish_voice_sample", "voice_catalog_fish_query_v1"}
        };
        Set<ConfigurationCatalog.Feature> expected = EnumSet.of(REPLY, COMMENT_AUTOMATION, COMMENT_REPLY,
                AUTOMATION_DISPATCH, DIRECT_MESSAGE_SPEECH, NATIVE_COMMENT_SPEECH);
        for (String[] catalog : catalogs) {
            ConfigurationChanges changes = ConfigurationChanges.between(
                    Map.of(catalog[0], "same response", catalog[1], ""),
                    Map.of(catalog[0], "same response", catalog[1], "new query"));
            Set<ConfigurationCatalog.Feature> actual = EnumSet.noneOf(ConfigurationCatalog.Feature.class);
            for (ConfigurationCatalog.Feature feature : ConfigurationCatalog.Feature.values()) {
                if (changes.affects(feature)) actual.add(feature);
            }
            assertEquals(catalog[1], expected, actual);
            assertFalse(catalog[1], ConfigKeys.TYPES.containsKey(catalog[1]));
        }
    }

    @Test public void removalsAndLegacyPrefixesUseTheSameDependenciesAsUpdates() {
        ConfigurationChanges removed = ConfigurationChanges.between(Map.of("playback_speed", "3"), Collections.emptyMap());
        assertTrue(removed.affects(PLAYBACK));
        assertTrue(removed.affects(GESTURE));
        assertFalse(removed.affects(AUTO_PLAY));
        assertConsumers("component_alpha_like", EnumSet.of(FEED_UI));
        assertConsumers("long_press_left", EnumSet.of(GESTURE));
        assertConsumers("third_party_get_template", EnumSet.of(DOWNLOAD, GESTURE));
        assertConsumers("relation_lists_refresh_token", EnumSet.of(FOLLOW_LISTS));
        assertConsumers("streak_retry_unknown_token", EnumSet.of(REPLY, COMMENT_REPLY, AUTOMATION_DISPATCH));
        assertConsumers("unrelated_runtime_key", EnumSet.noneOf(ConfigurationCatalog.Feature.class));
        ConfigurationChanges unchanged = ConfigurationChanges.between(Map.of("playback_speed", "2"), Map.of("playback_speed", "2"));
        for (ConfigurationCatalog.Feature feature : ConfigurationCatalog.Feature.values()) assertFalse(unchanged.affects(feature));
    }

    @Test public void defaultsAndPlaybackValidationShareOneContractWithoutBreakingOldBackups() {
        assertEquals("2", ConfigurationCatalog.settings().get("playback_speed").defaultValue);
        assertEquals("official", ConfigurationCatalog.settings().get("download_method").defaultValue);
        for (ConfigurationCatalog.Setting setting : ConfigurationCatalog.settings().values()) {
            if (setting.defaultValue != null) ConfigKeys.validate(setting.key, setting.defaultValue);
        }
        assertEquals("0.75", ConfigurationCatalog.validatePlaybackSpeed(" 0.75 "));
        assertEquals("2", ConfigurationCatalog.validatePlaybackSpeed("2.0"));
        assertEquals("4", ConfigurationCatalog.validatePlaybackSpeed("4"));
        for (String invalid : new String[]{"0", "0.25", "1.75", "2.75", "3.5", "4.01", "Infinity", "NaN", "text", ""}) {
            assertThrows(invalid, IllegalArgumentException.class, () -> ConfigurationCatalog.validatePlaybackSpeed(invalid));
            // Legacy transfer strings stay type-compatible and normalize instead of rejecting the backup.
            ConfigKeys.validate("playback_speed", invalid);
        }
        assertEquals("3", ConfigurationCatalog.normalizedPlaybackSpeed("3.5"));
        assertEquals("3", ConfigurationCatalog.normalizedPlaybackSpeed("2.75"));
        assertEquals("1.5", ConfigurationCatalog.normalizedPlaybackSpeed("1.75"));
        assertEquals("0.75", ConfigurationCatalog.normalizedPlaybackSpeed("0"));
        assertEquals("4", ConfigurationCatalog.normalizedPlaybackSpeed("4.01"));
        for (String invalid : new String[]{"Infinity", "NaN", "text", ""}) {
            assertEquals("2", ConfigurationCatalog.normalizedPlaybackSpeed(invalid));
        }
        assertEquals("2", ConfigurationCatalog.normalizedPlaybackSpeed(null));
        assertThrows(IllegalArgumentException.class, () -> ConfigKeys.validate("playback_speed", 2));
        assertThrows(IllegalArgumentException.class, () -> ConfigKeys.validate("minimum_duration_seconds", "2"));
    }

    private static void assertConsumers(String key, Set<ConfigurationCatalog.Feature> expected) {
        ConfigurationChanges changes = ConfigurationChanges.between(Collections.emptyMap(), Map.of(key, "changed"));
        Set<ConfigurationCatalog.Feature> actual = EnumSet.noneOf(ConfigurationCatalog.Feature.class);
        for (ConfigurationCatalog.Feature feature : ConfigurationCatalog.Feature.values()) {
            if (changes.affects(feature)) actual.add(feature);
        }
        assertEquals(key, expected, actual);
        ConfigurationCatalog.Setting setting = ConfigurationCatalog.settings().get(key);
        if (setting != null) assertEquals(key + " metadata", expected, setting.consumers);
    }
}
