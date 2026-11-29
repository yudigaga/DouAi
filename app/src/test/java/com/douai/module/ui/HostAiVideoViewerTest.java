package com.douai.module.ui;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.file.Files;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

public class HostAiVideoViewerTest {
    @Rule public TemporaryFolder directory = new TemporaryFolder();

    @Test public void localPlaybackUsesCanonicalPathOfAnExistingFile() throws Exception {
        File video = directory.newFile("conversation clip.mp4");
        Files.write(video.toPath(), new byte[] {1});
        File pathWithParent = new File(directory.newFolder("cache"), "../" + video.getName());

        assertEquals(video.getCanonicalPath(), HostAiVideoViewer.localPath(pathWithParent));
    }

    @Test public void localPlaybackRejectsMissingEmptyAndRelativeFiles() throws Exception {
        assertNull(HostAiVideoViewer.localPath(null));
        assertNull(HostAiVideoViewer.localPath(directory.getRoot()));
        assertNull(HostAiVideoViewer.localPath(new File(directory.getRoot(), "missing.mp4")));
        assertNull(HostAiVideoViewer.localPath(directory.newFile("empty.mp4")));
        assertNull(HostAiVideoViewer.localPath(new File("conversation clip.mp4")));
    }
}
