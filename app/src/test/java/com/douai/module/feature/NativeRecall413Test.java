package com.douai.module.feature;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = 35)
public final class NativeRecall413Test {
    @Test public void snapshotsRequireOrdinaryActorsAndRespectVisibilityControls() {
        assertTrue(NativeRecall413.ordinary(Map.of("s:recall_uid", "123"), 123, false));
        assertFalse(NativeRecall413.ordinary(Map.of("s:recall_uid", "456"), 123, false));
        assertFalse(NativeRecall413.ordinary(Map.of(), 123, false));
        assertTrue(NativeRecall413.ordinary(Map.of(), 123, true));
        for (String flag : new String[]{"s:ignore_visible", "a:recall_show_shield", "s:recall_role"}) {
            assertFalse(NativeRecall413.ordinary(Map.of("s:recall_uid", "123", flag, "1"), 123, false));
        }
    }

    @Test public void noticeShowsOneLocalCopyAndRemovesOnlyItsOwnSuffix() {
        String original = "对方撤回了一条消息";
        assertSame(original, NativeRecall413.append(original, null));
        CharSequence shown = NativeRecall413.append(original, "已接收的文本");
        assertEquals(original + "\n撤回前的消息\n已接收的文本", shown.toString());
        assertEquals(shown.toString(), NativeRecall413.append(shown, "已接收的文本").toString());
        assertEquals(original, NativeRecall413.append(shown, null).toString());
    }
}
