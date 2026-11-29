package com.douai.module.ui;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = 35)
public final class HostAiFileViewerTest {
    @Test public void readerContentKeepsTheNativeNavigationAndReplacesOnlyItsFragmentSlot() {
        Context context = RuntimeEnvironment.getApplication();
        LinearLayout chrome = new LinearLayout(context);
        View toolbar = new View(context);
        chrome.addView(toolbar);
        FrameLayout fragmentOnly = new FrameLayout(context) {
            @Override public void addView(View child, int index, ViewGroup.LayoutParams params) {
                throw new IllegalStateException("Would require a host Fragment");
            }
        };
        fragmentOnly.setId(0x7f0a63da);
        LinearLayout.LayoutParams layout = new LinearLayout.LayoutParams(-1, 0, 1f);
        chrome.addView(fragmentOnly, layout);
        View readerContent = new View(context);

        HostAiFileViewer.mountContent(chrome, readerContent, context);

        assertSame(toolbar, chrome.getChildAt(0));
        assertNull(fragmentOnly.getParent());
        View mount = chrome.getChildAt(1);
        assertEquals(0x7f0a63da, mount.getId());
        assertSame(layout, mount.getLayoutParams());
        assertSame(mount, readerContent.getParent());
    }
}
