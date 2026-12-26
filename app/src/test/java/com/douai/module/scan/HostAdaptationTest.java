package com.douai.module.scan;

import org.junit.Test;

import java.io.File;
import java.io.FileInputStream;
import java.util.HashSet;
import java.util.Set;

import static org.junit.Assert.*;

public final class HostAdaptationTest {
    @Test public void version410KeepsItsOwnProfileAndRejectsOtherVersionCodes() {
        HostAdaptation.Profile profile = HostAdaptation.forVersion(
                HostAdaptation.TARGET_PACKAGE, "41.0.0", 410001L);
        assertNotNull("41.0.0 must have a separate verified profile", profile);
        assertEquals("41.0.0", profile.versionName);
        assertEquals(410001L, profile.versionCode);
        assertNotEquals(HostAdaptation.PROFILE_406.rulesAsset, profile.rulesAsset);
        assertNotEquals(HostAdaptation.PROFILE_408.rulesAsset, profile.rulesAsset);
        assertFalse(profile.matchesRules(HostAdaptation.PROFILE_406.fingerprint));
        assertFalse(profile.matchesRules(HostAdaptation.PROFILE_408.fingerprint));
        assertNull(HostAdaptation.forVersion(HostAdaptation.TARGET_PACKAGE, "41.0.0", 400801L));
        assertNull(HostAdaptation.forVersion(HostAdaptation.TARGET_PACKAGE, "40.8.0", 410001L));
        assertNull(HostAdaptation.forVersion("other.application", "41.0.0", 410001L));
    }

    @Test public void versionEvidenceRequiresPackageNameAndActualVersionCode() {
        assertTrue(HostAdaptation.matchesVersion(HostAdaptation.TARGET_PACKAGE, "40.8.0", 400801L));
        assertTrue(HostAdaptation.matchesVersion(HostAdaptation.TARGET_PACKAGE, "40.6.0", 400601L));
        assertFalse(HostAdaptation.matchesVersion(HostAdaptation.TARGET_PACKAGE, "40.6.0", 400801L));
        assertFalse(HostAdaptation.matchesVersion(HostAdaptation.TARGET_PACKAGE, "40.8.0", 400601L));
        assertFalse(HostAdaptation.matchesVersion(HostAdaptation.TARGET_PACKAGE, "40.8.0", 40809985L));
        assertFalse(HostAdaptation.matchesVersion(HostAdaptation.TARGET_PACKAGE, "40.7.0", 400801L));
        assertFalse(HostAdaptation.matchesVersion("com.douai.module", "40.8.0", 400801L));
        assertFalse(HostAdaptation.matchesVersion(null, null, 0L));
    }

    @Test public void allProfilesKeepIndependentRulesAndImmutableResourceEvidence() throws Exception {
        Set<String> assets = new HashSet<>(), fingerprints = new HashSet<>();
        for (HostAdaptation.Profile profile : HostApkTestProfile.profiles()) {
            assertSame(profile, HostAdaptation.forVersion(profile.versionName, profile.versionCode));
            try (FileInputStream input = new FileInputStream(HostApkTestProfile.assetFile(profile.rulesAsset))) {
                assertEquals(profile.fingerprint, HostRuleSet.parse(input).getFingerprint());
            }
            assertEquals(51, profile.getFeedResources().size());
            assertThrows(UnsupportedOperationException.class, () -> profile.getFeedResources().clear());
            assertTrue("Each version needs an independent asset", assets.add(profile.rulesAsset));
            assertTrue("Each version needs an independent fingerprint", fingerprints.add(profile.fingerprint));
        }
        assertNotEquals(HostAdaptation.PROFILE_406.rulesAsset, HostAdaptation.PROFILE_408.rulesAsset);
        assertFalse(HostAdaptation.PROFILE_406.matchesRules(HostAdaptation.PROFILE_408.fingerprint));
        assertFalse(HostAdaptation.PROFILE_408.matchesRules(HostAdaptation.PROFILE_406.fingerprint));
        assertEquals("d5s", HostAdaptation.PROFILE_406.getFeedResources().get(2131369826));
        assertEquals("d5w", HostAdaptation.PROFILE_408.getFeedResources().get(2131369833));
    }

    @Test public void version417ExtendsThePreviousFeatureSetWithIndependentVerifiedRules() throws Exception {
        HostAdaptation.Profile profile = HostAdaptation.PROFILE_417;
        assertEquals("douyin-host-rules-41.7.0.tsv", profile.rulesAsset);
        assertFalse(profile.matchesRules(HostAdaptation.PROFILE_413.fingerprint));
        Set<String> previous = new HashSet<>(), current = new HashSet<>();
        try (FileInputStream oldRules = new FileInputStream(HostApkTestProfile.assetFile(HostAdaptation.PROFILE_413.rulesAsset));
             FileInputStream newRules = new FileInputStream(HostApkTestProfile.assetFile(profile.rulesAsset))) {
            for (HostRule rule : HostRuleSet.parse(oldRules).getRules()) previous.add(rule.getId());
            HostRuleSet rules = HostRuleSet.parse(newRules);
            assertTrue(profile.matchesRules(rules.getFingerprint()));
            assertTrue(HostAdaptation.matchesRules(rules.getFingerprint()));
            for (HostRule rule : rules.getRules()) current.add(rule.getId());
        }
        assertTrue(current.containsAll(previous));
        for (HostFeatureCatalog.Feature feature : HostFeatureCatalog.getFeatures()) {
            for (String id : feature.rulesFor(profile)) {
                assertTrue(feature.id + " references " + id, current.contains(id));
            }
        }
        assertTrue(current.containsAll(Set.of("digg_core_presenter_bind", "digg_view_model_like",
                "digg_view_model_state", "adv_ui_publish_attach", "adv_profile_render", "adv_profile_own",
                "adv_profile_root", "adv_profile_number", "adv_ui_hidden_recall_task",
                "adv_ui_hidden_background_task", "adv_ui_hidden_list_recall_task", "adv_im_cell_bind",
                "adv_im_cell_message", "adv_im_cell_recycle", "media_video_control", "comment_reply_notice_is_reply",
                "comment_request_factory")));
    }

    @Test public void version413BindsItsOwnRulesToItsProfile() throws Exception {
        HostAdaptation.Profile profile = HostAdaptation.forVersion("41.3.0", 410301L);
        assertNotNull(profile);
        try (FileInputStream input = new FileInputStream(HostApkTestProfile.assetFile(profile.rulesAsset))) {
            HostRuleSet rules = HostRuleSet.parse(input);
            assertTrue(profile.matchesRules(rules.getFingerprint()));
            assertTrue(HostAdaptation.matchesRules(rules.getFingerprint()));
            Set<String> ids = new HashSet<>();
            for (HostRule rule : rules.getRules()) ids.add(rule.getId());
            assertTrue(ids.containsAll(java.util.Arrays.asList("host_settings_activity", "host_settings_scroll",
                    "component_top_navigation", "component_bottom_navigation", "home_tab_select_or_refresh",
                    "feed_holder_page_selected", "auto_slide_panel_context", "auto_slide_comments_showing",
                    "comment_longpress_bind", "comment_panel_params", "adv_ui_black_spaces",
                    "component_bottom_space_visibility",
                    "component_short_progress_legacy", "component_short_progress_pro", "download_native_click",
                    "auto_comment_checked_request", "comment_reply_notice_fetch", "comment_reply_publish_root",
                    "adv_im_global_received", "adv_im_send", "auto_message_editor_bind",
                    "dm_auto_audio_insert", "dm_auto_audio_uploader", "comment_audio_model",
                    "auto_comment_audio_upload", "comment_publish_submit_checked", "comment_voice_preview_recorded",
                    "adv_ui_splash_gate", "adv_ui_teen_guide", "adv_ui_optional_update_display",
                    "adv_ui_insert_recommend_push", "adv_ui_insert_rank_data", "adv_ui_insert_rank_panel",
                    "adv_im_local_recall", "adv_im_recall_update_main", "adv_im_recall_update_split",
                    "adv_im_recall_legacy_notice", "adv_im_recall_modern_notice",
                    "dm_speech_record_event", "dm_speech_private_session", "portrait_comment_context_holder",
                    "comment_reply_own_fetch", "comment_reply_thread_fetch", "comment_reply_thread_builder",
                    "adv_player_sdk_nominal_speed_adjustment")));
            assertFalse(ids.contains("adv_ui_hidden_recall_task"));
        }
    }

    @Test public void staticEvidenceBindsThePackagedRulesAndFeatureReferences() throws Exception {
        File file = new File("src/main/assets/" + HostAdaptation.RULES_ASSET);
        if (!file.isFile()) file = new File("app/src/main/assets/" + HostAdaptation.RULES_ASSET);
        HostRuleSet rules;
        try (FileInputStream input = new FileInputStream(file)) { rules = HostRuleSet.parse(input); }
        assertEquals(HostAdaptation.VERIFIED_RULES_FINGERPRINT, rules.getFingerprint());
        assertFalse(HostAdaptation.matchesRules("changed"));
        assertFalse(HostAdaptation.matchesRules(null));
        Set<String> ids = new HashSet<>();
        for (HostRule rule : rules.getRules()) ids.add(rule.getId());
        for (HostFeatureCatalog.Feature feature : HostFeatureCatalog.getFeatures()) {
            for (String rule : feature.rules) assertTrue(feature.id + " references " + rule, ids.contains(rule));
        }
        assertEquals(51, HostAdaptation.getFeedResources().size());
        assertEquals("d5w", HostAdaptation.getFeedResources().get(2131369833));
        assertEquals("jcb", HostAdaptation.getFeedResources().get(2131378332));
        assertEquals("jdf", HostAdaptation.getFeedResources().get(2131378377));
        assertEquals("jdh", HostAdaptation.getFeedResources().get(2131378379));
        assertEquals("comment_layout", HostAdaptation.getFeedResources().get(2131371414));
        assertEquals("j_x", HostAdaptation.getFeedResources().get(2131379772));
    }

    @Test public void speechCapabilitiesCoverTheirScanAndRuntimeContractTargets() {
        HostFeatureCatalog.Feature comment = feature("comment_tts");
        assertEquals("feature.comment_tts.installed", comment.installedKey);
        assertTrue(comment.rules.containsAll(java.util.Arrays.asList("comment_publish_model",
                "comment_attachment_model", "comment_audio_model", "comment_publish_model_copy",
                "comment_attachment_copy", "comment_publish_submit", "comment_publish_submit_checked")));

        HostFeatureCatalog.Feature message = feature("dm_speech");
        assertEquals("feature.dm_speech.installed", message.installedKey);
        assertTrue(message.rules.containsAll(java.util.Arrays.asList("dm_speech_send", "dm_speech_input_api",
                "dm_speech_content", "dm_speech_edit_text", "dm_speech_send_click", "dm_speech_send_confirm",
                "dm_speech_conversation", "dm_speech_audio_create", "dm_speech_audio_destroy",
                "dm_speech_record_event", "dm_speech_record_model", "dm_speech_record_state",
                "dm_speech_upload_enqueue", "dm_speech_message_local_ext", "dm_speech_message_conversation")));
    }

    private static HostFeatureCatalog.Feature feature(String id) {
        for (HostFeatureCatalog.Feature feature : HostFeatureCatalog.getFeatures()) {
            if (id.equals(feature.id)) return feature;
        }
        throw new AssertionError("Missing capability diagnostic: " + id);
    }
}
