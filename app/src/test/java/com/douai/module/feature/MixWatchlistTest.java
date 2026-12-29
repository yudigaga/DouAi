package com.douai.module.feature;

import android.app.AlertDialog;
import android.content.DialogInterface;
import java.lang.reflect.Field;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;
import org.robolectric.shadows.ShadowAlertDialog;
import org.robolectric.shadows.ShadowLooper;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = 35)
@LooperMode(LooperMode.Mode.PAUSED)
public class MixWatchlistTest {
    @Rule public TemporaryFolder folder = new TemporaryFolder();
    private final MixEpisode first = new MixEpisode("10", "调色课", "102", 2, 6);
    private final MixEpisode second = new MixEpisode("10", "调色课", "104", 4, 8);
    private String accountId = "1";
    private NativeFollowLists accounts;
    private Object previous;
    private Host host;
    private PlaybackExpansionRuntime runtime;
    private ExecutorService worker;
    private MixProgressStore reader;

    static class Host extends PlaybackExpansionRuntimeTest.Fake {
        MixEpisode current;
        @Override public MixEpisode mixEpisode(String aid) {
            return current != null && current.aid().equals(aid) ? current : null;
        }
    }

    @Before public void setup() throws Exception {
        Field active = HostTargets.field(NativeFollowLists.class, "active");
        previous = active.get(null);
        accounts = new NativeFollowLists(() -> new NativeFollowLists.Account(accountId, "sec"),
                (kind, query) -> { throw new IllegalStateException(); }, null);
        active.set(null, accounts);
        host = new Host();
        runtime = new PlaybackExpansionRuntime(host, folder.getRoot());
        worker = (ExecutorService) HostTargets.field(PlaybackExpansionRuntime.class, "io").get(runtime);
        reader = new MixProgressStore(folder.getRoot());
    }

    @After public void close() throws Exception {
        runtime.close();
        assertTrue(worker.awaitTermination(5, TimeUnit.SECONDS));
        reader.close();
        accounts.close();
        HostTargets.field(NativeFollowLists.class, "active").set(null, previous);
        host.owner.finish();
    }

    private void drain() throws Exception {
        worker.submit(() -> { }).get(5, TimeUnit.SECONDS);
        ShadowLooper.idleMainLooper();
    }

    private void select(MixEpisode episode, long position) throws Exception {
        host.current = episode;
        host.aid = episode.aid();
        host.position = position;
        runtime.enter(episode.aid(), new Object(), host.owner);
        drain();
    }

    private AlertDialog manage() throws Exception {
        runtime.mixes.manage(host.owner, host.current);
        drain();
        AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
        assertNotNull(dialog);
        assertTrue(dialog.isShowing());
        return dialog;
    }

    private void confirm(AlertDialog dialog) throws Exception {
        dialog.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
        ShadowLooper.idleMainLooper();
        drain();
    }

    @Test public void onlyExplicitlyAddedMixRecordsVerifiedPositionsWhileGlobalResumeStaysOff() throws Exception {
        select(first, 12_000);
        runtime.progress();
        drain();
        assertTrue(reader.list("1", null).isEmpty());
        confirm(manage());
        assertTrue(runtime.mixes.tracking());
        assertEquals(12_000, reader.list("1", null).get(0).resumeAt());
        host.position = 21_000;
        runtime.progress();
        host.position = 23_000;
        runtime.progress();
        select(second, 14_000);
        runtime.progress();
        drain();
        List<MixProgressStore.Entry> known = reader.list("1", "10");
        assertEquals(2, known.size());
        assertEquals(23_000, known.get(0).resumeAt());
        assertEquals(14_000, known.get(1).resumeAt());
        assertEquals(second, reader.list("1", null).get(0).episode());
        assertEquals("off", host.mode);
        assertFalse(new java.io.File(folder.getRoot(), "1.resume").exists());
        assertEquals(0, host.seeks);
        confirm(manage());
        assertFalse(runtime.mixes.tracking());
        runtime.progress();
        drain();
        assertTrue(reader.list("1", null).isEmpty());
    }

    @Test public void verifiedCompletionClearsTheOldResumeEvenIfTheLastProgressEventWasMissing() throws Exception {
        select(first, 12_000);
        confirm(manage());
        host.position = 0;
        host.ended = true;
        assertFalse(runtime.completion(first.aid(), 3));
        host.position = 12_000;
        runtime.suspend();
        drain();
        assertEquals(-1, reader.list("1", "10").get(0).resumeAt());
    }

    @Test public void loopCompletionMustNotMarkTheWholeEpisodeFinished() throws Exception {
        select(first, 12_000);
        confirm(manage());
        assertTrue(runtime.repeatSubtitle(host.owner, "1", first.aid(), 58000, 60000));
        host.position = 0;
        host.ended = true;
        assertTrue(runtime.completion(first.aid(), 2));
        drain();
        assertEquals(12_000, reader.list("1", "10").get(0).resumeAt());
    }

    @Test public void changedSelectionOrAccountCannotApplyAnOldJoin() throws Exception {
        select(first, 12_000);
        AlertDialog firstDialog = manage();
        select(second, 14_000);
        confirm(firstDialog);
        assertTrue(reader.list("1", null).isEmpty());
        AlertDialog secondDialog = manage();
        accountId = "2";
        confirm(secondDialog);
        assertTrue(reader.list("1", null).isEmpty());
        assertTrue(reader.list("2", null).isEmpty());
    }

    @Test public void pendingExplicitJumpDoesNotReplaceAnEarlierPosition() throws Exception {
        select(first, 31_000);
        confirm(manage());
        host.bookmarkAid = first.aid();
        host.position = 2_000;
        runtime.progress();
        runtime.suspend();
        drain();
        assertEquals(31_000, reader.list("1", null).get(0).resumeAt());
    }
}
