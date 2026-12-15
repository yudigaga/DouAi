package com.douai.module.feature;

import java.util.function.BiConsumer;
import java.util.function.Consumer;

/** Cumulative model text crosses to the main thread immediately at the edges and once per frame in between. */
final class CommentAiTextUpdates {
    private final Consumer<Runnable> post;
    private final Consumer<Runnable> nextFrame;
    private final BiConsumer<String, Boolean> publish;
    private String pending;
    private boolean started, scheduled, finished;
    private volatile boolean cancelled;
    private int partials, posts;

    CommentAiTextUpdates(Consumer<Runnable> post, Consumer<Runnable> nextFrame, BiConsumer<String, Boolean> publish) {
        this.post = post;
        this.nextFrame = nextFrame;
        this.publish = publish;
    }

    synchronized void partial(String text) {
        if (finished || text == null || text.isEmpty()) return;
        partials++;
        if (!started) {
            if (text.trim().isEmpty()) return;
            started = true;
            scheduled = true;
            posts++;
            post.accept(() -> first(text));
        } else {
            pending = text;
            if (!scheduled) scheduleFrame();
        }
    }

    private void first(String text) {
        if (cancelled) return;
        publish.accept(text, false);
        synchronized (this) {
            // A vsync callback can overtake a Handler message. Admit frames only after the first text.
            scheduled = false;
            if (pending != null) scheduleFrame();
        }
    }

    private void scheduleFrame() {
        scheduled = true;
        posts++;
        nextFrame.accept(this::flush);
    }

    private void flush() {
        String text;
        synchronized (this) {
            scheduled = false;
            text = pending;
            pending = null;
        }
        if (text != null && !cancelled) publish.accept(text, false);
    }

    synchronized void finish(String answer) {
        if (finished) return;
        finished = true;
        pending = null;
        posts++;
        post.accept(() -> {
            if (!cancelled) publish.accept(answer, true);
        });
    }

    synchronized void cancel() {
        cancelled = finished = true;
        pending = null;
    }

    synchronized String counts() { return "; partials=" + partials + "; main_posts=" + posts; }
}
