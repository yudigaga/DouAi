package com.douai.module.feature;

import android.app.Activity;
import android.view.View;

import com.douai.module.config.LocalOptions;
import com.douai.module.scan.HostAdaptation;
import com.douai.module.scan.HostCandidate;
import com.douai.module.scan.HostScanReport;
import com.douai.module.scan.RuleScanResult;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.File;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;

@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = 35)
public final class CommentVoiceHookTest {
    @Rule public final TemporaryFolder temporary = new TemporaryFolder();

    @Test public void replacementPreservesSynthesizedSpeechButStillReplacesUserRecordings() throws Throwable {
        NativeMessagingHooksTest.Framework framework = new NativeMessagingHooksTest.Framework();
        try (CommentVoiceHook hook = CommentVoiceHook.install(framework.api, report(), getClass().getClassLoader(),
                new LocalOptions(Map.of("comment_voice_replace", true)), ignored -> { })) {
            File replacement = temporary.newFile("replacement.audio");
            prepare(hook, replacement);
            Method upload = Upload.class.getMethod("upload", Object.class, String.class);
            for (String folder : new String[]{"douai-tts", "douai-private-voice"}) {
                File speech = new File(temporary.newFolder(folder), "voice.m4a");
                assertEquals(speech.getAbsolutePath(), framework.invoke(upload, null, new Object(), speech.getAbsolutePath()));
            }
            assertEquals(replacement.getAbsolutePath(), framework.invoke(upload, null, new Object(),
                    temporary.newFile("recording.m4a").getAbsolutePath()));
        }
    }

    @Test public void douyin413ReplacesOnlyTheCurrentRecordingAndRestoresTheEventAfterFailure() throws Throwable {
        HostAdaptation.Profile previous = HostAdaptation.currentProfile();
        HostAdaptation.setCurrentProfile(HostAdaptation.PROFILE_413);
        Activity activity = Robolectric.buildActivity(Activity.class).setup().visible().get();
        View anchor = new View(activity) {
            @Override public boolean hasWindowFocus() { return true; }
        };
        activity.setContentView(anchor);
        org.robolectric.shadows.ShadowLooper.idleMainLooper();
        NativeMessagingHooksTest.Framework framework = new NativeMessagingHooksTest.Framework();
        Method source = Preview.class.getMethod("recorded", Recording.class);
        List<RuleScanResult> rules = new ArrayList<>();
        add(rules, "comment_voice_preview_recorded", source);
        rules.add(new RuleScanResult("comment_voice_preview_model", "comment", Collections.singletonList(
                new HostCandidate("fixture.apk", "classes.dex", HostTargets.descriptor(Recording.class), "", ""))));
        try (CommentVoiceHook hook = CommentVoiceHook.install(framework.api,
                new HostScanReport("fixture", rules, false), getClass().getClassLoader(),
                new LocalOptions(Map.of("comment_voice_replace", true)), ignored -> { })) {
            File replacement = temporary.newFile("replacement.audio");
            prepare(hook, replacement);
            File recording = temporary.newFile("recording.m4a");
            List<Float> originalWave = List.of(0.5f);
            Recording event = new Recording();
            event.LIZIZ = recording;
            event.LIZJ = originalWave;
            event.LIZLLL = 2200L;
            Preview preview = new Preview(anchor);

            assertThrows(InvocationTargetException.class, () -> framework.invoke(source, preview, event));

            assertSame(replacement, preview.previewFile);
            assertEquals(Long.valueOf(1000), preview.previewDuration);
            assertEquals(CommentAudioWaveform.nativeFallback(), preview.previewWave);
            assertSame(recording, event.LIZIZ);
            assertSame(originalWave, event.LIZJ);
            assertEquals(Long.valueOf(2200), event.LIZLLL);
        } finally {
            activity.finish();
            HostAdaptation.setCurrentProfile(previous);
        }
    }

    private static void prepare(CommentVoiceHook hook, File replacement) throws Exception {
        Class<?> prepared = Class.forName(CommentVoiceHook.class.getName() + "$Prepared");
        Constructor<?> constructor = prepared.getDeclaredConstructor(File.class, long.class);
        constructor.setAccessible(true);
        HostTargets.field(CommentVoiceHook.class, "prepared").set(hook, constructor.newInstance(replacement, 1000L));
    }

    private static HostScanReport report() throws Exception {
        List<RuleScanResult> rules = new ArrayList<>();
        add(rules, "comment_audio_upload", Upload.class.getMethod("upload", Object.class, String.class));
        add(rules, "comment_uploader_path", Upload.class.getMethod("path", String.class));
        add(rules, "comment_uploader_listener", Upload.class.getMethod("listener", Object.class));
        add(rules, "comment_audio_notify", Upload.class.getMethod("notify", int.class, int.class, Object.class));
        return new HostScanReport("fixture", rules, false);
    }

    private static void add(List<RuleScanResult> rules, String id, Method method) {
        rules.add(new RuleScanResult(id, "comment", Collections.singletonList(new HostCandidate("fixture.apk", "classes.dex",
                HostTargets.descriptor(method.getDeclaringClass()), method.getName(), HostTargets.descriptor(method)))));
    }

    public static final class Upload {
        public static String upload(Object state, String path) { return path; }
        public void path(String path) { }
        public void listener(Object listener) { }
        public void notify(int status, int extra, Object info) { }
    }

    public static final class Recording {
        public File LIZIZ;
        public List<Float> LIZJ;
        public Long LIZLLL;
    }

    public static final class Preview {
        public View t;
        File previewFile;
        Long previewDuration;
        List<Float> previewWave;

        Preview(View anchor) { t = anchor; }

        public void recorded(Recording recording) {
            previewFile = recording.LIZIZ;
            previewDuration = recording.LIZLLL;
            previewWave = recording.LIZJ;
            throw new IllegalStateException("Fixture preview error");
        }
    }
}
