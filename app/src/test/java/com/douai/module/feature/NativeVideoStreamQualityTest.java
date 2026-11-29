package com.douai.module.feature;

import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

public final class NativeVideoStreamQualityTest {
    @Test public void highestResolutionWinsAndFpsBreaksTiesWithinTheTier() {
        var lowFast = track(1080, 120, 8_000_000, 0);
        var highSlow = track(2160, 30, 16_000_000, 3);
        var highFast = track(2160, 60, 12_000_000, 0);
        assertSame(highFast, NativeVideoStreamQuality.highest(highSlow, List.of(lowFast, highSlow, highFast)));
    }

    @Test public void equalFpsPrefersTheHigherDynamicRangeAndThenBitrate() {
        var sdr = track(1080, 60, 6_000_000, 0);
        var hdr = track(1080, 60, 5_000_000, 1);
        var hdrBetter = track(1080, 60, 7_000_000, 1);
        assertSame(hdrBetter, NativeVideoStreamQuality.highest(sdr, List.of(hdr, hdrBetter)));
    }

    @Test public void missingFpsDoesNotReplaceKnownFpsAtTheSameResolution() {
        var known = track(1080, 24, 3_000_000, 0);
        var unknown = track(1080, -1, 8_000_000, 0);
        assertSame(known, NativeVideoStreamQuality.highest(known, List.of(unknown)));
    }

    @Test public void eachVideoStartsFromItsOwnHostChoiceAndStableTiesKeepIt() {
        var first = track(2160, 60, 9_000_000, 0);
        var second = track(720, 24, 800_000, 0);
        var same = track(720, 24, 800_000, 0);
        assertSame(first, NativeVideoStreamQuality.highest(first, List.of()));
        assertSame(second, NativeVideoStreamQuality.highest(second, List.of(same)));
        assertNull(NativeVideoStreamQuality.highest(null, List.of(second)));
    }

    private static NativeVideoStreamQuality.Track track(int resolution, long fps, int bitrate, int hdr) {
        return new NativeVideoStreamQuality.Track(new Object(), resolution, fps, hdr, bitrate);
    }
}
