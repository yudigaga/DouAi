package com.douai.module.feature;

import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = 35)
public final class CommentAiTextUpdatesTest {
    private final ArrayDeque<Runnable> immediate = new ArrayDeque<>();
    private final ArrayDeque<Runnable> frames = new ArrayDeque<>();
    private final List<JSONObject> dispatched = new ArrayList<>();
    private final AtomicInteger posts = new AtomicInteger();
    private final CommentAiNativeStream stream = new CommentAiNativeStream("conversation", 1, "question", "card");
    private final CommentAiTextUpdates updates = new CommentAiTextUpdates(
            action -> { posts.incrementAndGet(); immediate.add(action); },
            action -> { posts.incrementAndGet(); frames.add(action); },
            (text, complete) -> dispatched.add(stream.update(text, complete)));

    @Test public void denseBurstsProduceAnImmediateFirstWordOneAppendPerFrameAndTheExactFinalAnswer() throws Exception {
        stream.firstFrame();
        CommentAiNativeStream reference = new CommentAiNativeStream("conversation", 1, "question", "card");
        reference.firstFrame();
        StringBuilder cumulative = new StringBuilder();
        int unbatched = 0;
        for (int frame = 0; frame < 3; frame++) {
            for (int piece = 0; piece < 100; piece++) {
                String text = cumulative.append("中").append(piece).append("😀").toString();
                updates.partial(text);
                if (reference.update(text, false) != null) unbatched++;
            }
            if (frame == 0) {
                assertTrue(frames.isEmpty());
                assertEquals(1, immediate.size());
                immediate.remove().run();
                assertEquals("中0😀", appended(dispatched.get(0)));
            }
            assertTrue(immediate.isEmpty());
            assertEquals(1, frames.size());
            frames.remove().run();
            assertEquals(frame + 2, dispatched.size());
        }
        String full = cumulative.append("。").toString();
        if (reference.update(full, true) != null) unbatched++;
        updates.finish(full);
        assertEquals(1, immediate.size());
        assertTrue(frames.isEmpty());
        immediate.remove().run();
        StringBuilder actual = new StringBuilder();
        for (JSONObject event : dispatched) actual.append(appended(event));
        assertEquals(full, actual.toString());
        assertTrue(command(dispatched.get(4)).getBoolean("chunk_end"));
        assertEquals(301, unbatched);
        assertEquals(5, posts.get());
        assertEquals(5, dispatched.size());
        assertEquals("; partials=300; main_posts=5", updates.counts());
    }

    @Test public void finalCorrectionBypassesAndInvalidatesThePendingFrame() throws Exception {
        stream.firstFrame();
        updates.partial("provisional");
        immediate.remove().run();
        updates.partial("provisional answer");
        assertEquals(1, frames.size());
        updates.finish("authoritative");
        immediate.remove().run();
        updates.partial("late");
        updates.finish("late");
        frames.remove().run();
        assertEquals(2, dispatched.size());
        assertTrue(immediate.isEmpty());
        JSONObject replacement = command(dispatched.get(1));
        assertEquals("Replace", replacement.getString("cmd"));
        assertTrue(replacement.getBoolean("chunk_end"));
        assertTrue(replacement.getJSONObject("container_info").toString().contains("authoritative"));
    }

    @Test public void completionBeforeMainThreadDrainOrdersFirstTextBeforeTerminalAndDropsIntermediates() throws Exception {
        stream.firstFrame();
        updates.partial(" ");
        updates.partial(" a");
        updates.partial(" ab");
        updates.finish(" abc");
        assertEquals(2, immediate.size());
        immediate.remove().run();
        immediate.remove().run();
        assertEquals(" a", appended(dispatched.get(0)));
        assertEquals("bc", appended(dispatched.get(1)));
        assertTrue(frames.isEmpty());
    }

    @Test public void cancellationDropsBothQueuedImmediatePostsAndPendingFrameUpdates() {
        stream.firstFrame();
        updates.partial("old");
        updates.partial("old answer");
        updates.finish("old answer");
        updates.cancel();
        immediate.forEach(Runnable::run);
        assertTrue(dispatched.isEmpty());
        assertTrue(frames.isEmpty());

        CommentAiTextUpdates next = new CommentAiTextUpdates(immediate::add, frames::add,
                (text, complete) -> dispatched.add(stream.update(text, complete)));
        immediate.clear();
        next.partial("new");
        immediate.remove().run();
        next.partial("newer");
        next.cancel();
        next.finish("cancelled answer");
        frames.remove().run();
        assertTrue(immediate.isEmpty());
        assertEquals(1, dispatched.size());
    }

    private static JSONObject command(JSONObject event) throws Exception {
        return event.getJSONArray("data").getJSONObject(0);
    }

    private static String appended(JSONObject event) throws Exception {
        JSONObject command = command(event);
        assertEquals("Append", command.getString("cmd"));
        return command.getJSONObject("display").getJSONObject("display").getJSONArray("generation_spans")
                .getJSONObject(0).getJSONObject("text").getString("content");
    }
}
