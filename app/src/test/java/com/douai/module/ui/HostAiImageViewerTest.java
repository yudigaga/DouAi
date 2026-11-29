package com.douai.module.ui;

import android.content.Intent;
import android.net.Uri;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.File;
import java.util.List;

import static org.junit.Assert.assertEquals;

@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = 35)
public final class HostAiImageViewerTest {
    @Test public void nativeViewerReceivesOnlyTheOwnedImageAndItsSelectedIndex() {
        File image = new File("/data/user/0/com.ss.android.ugc.aweme/cache/owned-image.png");
        Intent intent = HostAiImageViewer.previewIntent(List.of(image), 0, "fixture-launch");
        assertEquals("com.ss.android.ugc.aweme", intent.getComponent().getPackageName());
        assertEquals("com.bytedance.bdp.bdpplatform.service.image.PreviewImageActivity",
                intent.getComponent().getClassName());
        assertEquals(List.of(Uri.fromFile(image).toString()), intent.getStringArrayListExtra("images"));
        assertEquals(0, intent.getIntExtra("selectedIndex", -1));
        assertEquals(0, intent.getFlags() & (Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION));
    }

    @Test public void nativeGalleryReceivesMessageOrderAndStartsOnTheClickedImage() {
        File first = new File("/data/user/0/com.ss.android.ugc.aweme/cache/first.png");
        File second = new File("/data/user/0/com.ss.android.ugc.aweme/cache/second.jpg");
        File third = new File("/data/user/0/com.ss.android.ugc.aweme/cache/third.webp");
        Intent intent = HostAiImageViewer.previewIntent(List.of(first, second, third), 1, "fixture-gallery");

        assertEquals(List.of(Uri.fromFile(first).toString(), Uri.fromFile(second).toString(), Uri.fromFile(third).toString()),
                intent.getStringArrayListExtra("images"));
        assertEquals(1, intent.getIntExtra("selectedIndex", -1));
        assertEquals(0, intent.getFlags() & (Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION));
    }
}
