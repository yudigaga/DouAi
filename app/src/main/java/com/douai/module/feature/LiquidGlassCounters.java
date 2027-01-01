package com.douai.module.feature;

/** Window-local UI-thread counters. Samples describe module calls, not presented frames. */
final class LiquidGlassCounters {
    long preDraws, draws, invalidations, requests, layouts, layoutWrites, writes, gravityFrames, copies, measurements;
    long commentChecks, commentWrites, clearanceChecks, clearanceWrites, clearanceRetries, drawCancels;

    String summary() {
        return "window=" + Integer.toHexString(System.identityHashCode(this))
                + ";pre_draw=" + preDraws + ";draw=" + draws + ";invalidate=" + invalidations
                + ";request_frame=" + requests + ";request_layout=" + layouts
                + ";layout_writes=" + layoutWrites + ";motion_writes=" + writes
                + ";gravity_frames=" + gravityFrames + ";pixel_copy=" + copies + ";measure=" + measurements
                + ";comment_checks=" + commentChecks + ";comment_writes=" + commentWrites
                + ";clearance_checks=" + clearanceChecks + ";clearance_writes=" + clearanceWrites
                + ";clearance_retries=" + clearanceRetries + ";draw_cancel=" + drawCancels;
    }
}
