package com.douai.module.feature;

import android.view.View;
import android.widget.EditText;

import com.douai.module.scan.HostAdaptation;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = 35)
public final class DirectMessageSpeech413Test {
    @Test public void clickMustBeTheBoundNativeSendControlAndBranch() {
        View send = new View(RuntimeEnvironment.getApplication());
        View other = new View(RuntimeEnvironment.getApplication());
        HostAdaptation.Profile previous = HostAdaptation.currentProfile();
        try {
            HostAdaptation.setCurrentProfile(HostAdaptation.PROFILE_413);
            assertTrue(DirectMessageSpeech413.isPrimarySendClick(316, send, send));
            assertFalse(DirectMessageSpeech413.isPrimarySendClick(295, send, send));
            assertFalse(DirectMessageSpeech413.isPrimarySendClick(315, send, send));
            assertFalse(DirectMessageSpeech413.isPrimarySendClick(316, send, other));
            assertFalse(DirectMessageSpeech413.isPrimarySendClick(316, null, null));
            HostAdaptation.setCurrentProfile(HostAdaptation.PROFILE_417);
            assertTrue(DirectMessageSpeech413.isPrimarySendClick(295, send, send));
            assertFalse(DirectMessageSpeech413.isPrimarySendClick(316, send, send));
            assertFalse(DirectMessageSpeech413.isPrimarySendClick(295, send, other));
        } finally {
            HostAdaptation.setCurrentProfile(previous);
        }
    }

    @Test public void onlyTheMatchingSynchronousSendCanConsumeTheClickOnce() {
        Object drawer = new Object();
        Object session = new Object();
        EditText editor = new EditText(RuntimeEnvironment.getApplication());
        DirectMessageSpeech413.Click permit = new DirectMessageSpeech413.Click(drawer, session, editor, "#合成样例");
        assertFalse(permit.consume(new Object(), session, editor, "#合成样例"));
        assertFalse(permit.consume(drawer, new Object(), editor, "#合成样例"));
        assertFalse(permit.consume(drawer, session, new EditText(RuntimeEnvironment.getApplication()), "#合成样例"));
        assertFalse(permit.consume(drawer, session, editor, "#另一条样例"));
        assertTrue(permit.consume(drawer, session, editor, "#合成样例"));
        assertFalse(permit.consume(drawer, session, editor, "#合成样例"));
    }
}
