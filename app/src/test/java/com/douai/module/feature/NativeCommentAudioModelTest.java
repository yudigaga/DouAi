package com.douai.module.feature;

import org.junit.Test;

import java.io.File;
import java.util.List;

import static org.junit.Assert.*;

public final class NativeCommentAudioModelTest {
    @Test public void usesTheOriginalConstructorForOlderAudioModels() throws Exception {
        NativeCommentAudioModel factory = NativeCommentAudioModel.resolve(LegacyAudio.class);
        File file = new File("comment.m4a");
        List<Float> waveform = List.of(0.0f, 0.5f);
        LegacyAudio audio = (LegacyAudio) factory.create(file, waveform, 4200);

        assertTrue(factory.isInstance(audio));
        assertSame(file, audio.file);
        assertSame(waveform, audio.waveform);
        assertEquals(Long.valueOf(4200), audio.duration);
        assertFalse(factory.isInstance(new Object()));
    }

    @Test public void refusesAnUnrelatedTypeWithoutTheStockConstructor() {
        assertThrows(NoSuchMethodException.class, () -> NativeCommentAudioModel.resolve(Object.class));
    }

    public static final class LegacyAudio {
        final File file;
        final List<Float> waveform;
        final Long duration;

        public LegacyAudio(File file, List<Float> waveform, Long duration) {
            this.file = file;
            this.waveform = waveform;
            this.duration = duration;
        }
    }
}
