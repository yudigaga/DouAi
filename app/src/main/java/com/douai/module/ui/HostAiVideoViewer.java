package com.douai.module.ui;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.graphics.SurfaceTexture;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.SeekBar;

import com.douai.module.diagnostics.DouAiLog;
import com.douai.module.scan.HostAdaptation;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

/** The IM video layout and player for a video already saved by the AI conversation. */
final class HostAiVideoViewer extends Dialog implements TextureView.SurfaceTextureListener {
    private static final int VIDEO_PAGE = 0x7f0d1785;
    private static final int VIDEO_ITEM = 0x7f0d1a64;
    private static final int VIDEO_SEEK_LAYOUT = 0x7f0d18f2;
    private static final int VIDEO_LIST = 0x7f0a53c8;
    private static final int BACK = 0x7f0a1163;
    private static final int VIEWPORT = 0x7f0a677d;
    private static final int VIDEO_TEXTURE = 0x7f0ab0d4;
    private static final int VIDEO_COVER = 0x7f0a9d03;
    private static final int VIDEO_STATUS = 0x7f0a3321;
    private static final int VIDEO_PLAY = 0x7f0a613d;
    private static final int VIDEO_SEEK_CONTAINER = 0x7f0a5399;
    private static final int VIDEO_SEEK = 0x7f0a539c;
    private static final int START_TIMEOUT_MS = 8_000;
    private static final int PROGRESS_INTERVAL_MS = 250;

    private final Activity owner;
    private final String path;
    private final Runnable onPlaybackFailure;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable progressUpdate = this::updateProgress;
    private final Runnable startTimeout = this::playbackFailed;
    private final FrameLayout viewport;
    private final TextureView video;
    private final View play;
    private final SeekBar seek;
    private final Method getSurface;
    private final PlayerMethods player;
    private Object engine;
    private boolean active;
    private boolean paused;
    private boolean ended;
    private boolean dragging;
    private int videoWidth;
    private int videoHeight;

    static Dialog create(Activity owner, File file, Runnable onPlaybackFailure) {
        if (owner == null || owner.isFinishing() || owner.isDestroyed()) return null;
        try {
            HostAdaptation.Profile profile = HostNativeChatViews.profileFor(owner);
            if (!HostAdaptation.is413Or417(profile)) return null;
            String path = localPath(file);
            if (path == null) return null;
            return new HostAiVideoViewer(owner, path, onPlaybackFailure, profile == HostAdaptation.PROFILE_417);
        } catch (IOException | ReflectiveOperationException | RuntimeException | LinkageError failure) {
            logFailure("bind_failed");
            return null;
        }
    }

    static String localPath(File file) throws IOException {
        if (file == null || !file.isAbsolute() || !file.isFile() || !file.canRead() || file.length() == 0) {
            return null;
        }
        return file.getCanonicalPath();
    }

    private HostAiVideoViewer(Activity owner, String path, Runnable onPlaybackFailure, boolean host417)
            throws ReflectiveOperationException {
        super(owner, android.R.style.Theme_Material_NoActionBar_Fullscreen);
        this.owner = owner;
        this.path = path;
        this.onPlaybackFailure = onPlaybackFailure;
        player = new PlayerMethods(owner.getClassLoader());

        setOwnerActivity(owner);
        setCanceledOnTouchOutside(false);
        LayoutInflater inflater = LayoutInflater.from(owner);
        ViewGroup page = (ViewGroup) inflater.inflate(host417 ? 0x7f0d1752 : VIDEO_PAGE, null);
        View list = requireView(page, host417 ? 0x7f0a536d : VIDEO_LIST, View.class);
        View back = requireView(page, BACK, View.class);
        FrameLayout item = (FrameLayout) inflater.inflate(host417 ? 0x7f0d1a3e : VIDEO_ITEM, page, false);
        ViewGroup.LayoutParams listParams = list.getLayoutParams();
        listParams.width = MATCH_PARENT;
        listParams.height = MATCH_PARENT;
        int index = page.indexOfChild(list);
        page.removeViewAt(index);
        page.addView(item, index, listParams);
        back.setOnClickListener(view -> dismiss());

        viewport = requireView(item, host417 ? 0x7f0a6703 : VIEWPORT, FrameLayout.class);
        video = requireView(viewport, host417 ? 0x7f0ab037 : VIDEO_TEXTURE, TextureView.class);
        getSurface = video.getClass().getMethod("getSurface");
        requireView(viewport, host417 ? 0x7f0a9c93 : VIDEO_COVER, View.class).setVisibility(View.GONE);
        requireView(viewport, host417 ? 0x7f0a32ef : VIDEO_STATUS, View.class).setVisibility(View.GONE);
        play = requireView(viewport, host417 ? 0x7f0a60ca : VIDEO_PLAY, View.class);
        play.setContentDescription("播放视频");
        play.setOnClickListener(view -> togglePlayback());
        viewport.setOnClickListener(view -> togglePlayback());
        viewport.addOnLayoutChangeListener((view, left, top, right, bottom, oldLeft, oldTop, oldRight,
                oldBottom) -> resizeVideo());
        video.setSurfaceTextureListener(this);

        View controls = inflater.inflate(host417 ? 0x7f0d18c2 : VIDEO_SEEK_LAYOUT, item, false);
        item.addView(controls, new FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.BOTTOM));
        requireView(controls, host417 ? 0x7f0a533e : VIDEO_SEEK_CONTAINER, View.class).setVisibility(View.VISIBLE);
        seek = requireView(controls, host417 ? 0x7f0a5341 : VIDEO_SEEK, SeekBar.class);
        // The stock seek bar also supports the Android drag listener when the thumb is anchored.
        seek.getClass().getMethod("setAnchor", boolean.class).invoke(seek, true);
        seek.setContentDescription("视频进度");
        seek.setVisibility(View.VISIBLE);
        seek.setEnabled(false);
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onStartTrackingTouch(SeekBar bar) { dragging = true; }

            @Override public void onProgressChanged(SeekBar bar, int value, boolean fromUser) {
                if (fromUser && !dragging) seekTo(value);
            }

            @Override public void onStopTrackingTouch(SeekBar bar) {
                dragging = false;
                seekTo(bar.getProgress());
            }
        });

        setContentView(page);
        Window window = getWindow();
        if (window != null) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE);
    }

    @Override protected void onStart() {
        super.onStart();
        Window window = getWindow();
        if (window != null) window.setLayout(MATCH_PARENT, MATCH_PARENT);
        active = true;
        main.postDelayed(startTimeout, START_TIMEOUT_MS);
        if (video.isAvailable()) startPlayback();
    }

    @Override protected void onStop() {
        active = false;
        releasePlayback();
        super.onStop();
    }

    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (!hasFocus && active && engine != null && !paused && !ended) togglePlayback();
    }

    @Override public void onSurfaceTextureAvailable(SurfaceTexture texture, int width, int height) {
        startPlayback();
    }

    @Override public void onSurfaceTextureSizeChanged(SurfaceTexture texture, int width, int height) { }

    @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture texture) {
        releasePlayback();
        return true; // The host view releases its own Surface and SurfaceTexture.
    }

    @Override public void onSurfaceTextureUpdated(SurfaceTexture texture) { }

    private void startPlayback() {
        if (!active || engine != null) return;
        try {
            Surface surface = (Surface) getSurface.invoke(video);
            if (surface == null || !surface.isValid()) return;
            Object current = player.constructor.newInstance(owner, 0);
            engine = current;
            Object listener = Proxy.newProxyInstance(player.listener.getClassLoader(),
                    new Class<?>[]{player.listener}, (proxy, method, args) -> {
                        return switch (method.getName()) {
                            case "equals" -> proxy == args[0];
                            case "hashCode" -> System.identityHashCode(proxy);
                            case "toString" -> "DouAi native video listener";
                            case "onError" -> {
                                main.post(() -> {
                                    if (engine == current) playbackFailed();
                                });
                                yield null;
                            }
                            case "onVideoSizeChanged" -> {
                                int width = (int) args[1];
                                int height = (int) args[2];
                                main.post(() -> {
                                    if (engine == current && width > 0 && height > 0) {
                                        videoWidth = width;
                                        videoHeight = height;
                                        resizeVideo();
                                    }
                                });
                                yield null;
                            }
                            case "onCompletion" -> {
                                main.post(() -> {
                                    if (engine == current) {
                                        ended = true;
                                        play.setVisibility(View.VISIBLE);
                                    }
                                });
                                yield null;
                            }
                            case "onSetSurface" -> 0;
                            default -> null;
                        };
                    });
            player.setListener.invoke(current, listener);
            player.setSurface.invoke(current, surface);
            player.setLocalUrl.invoke(current, path);
            player.play.invoke(current);
            paused = false;
            ended = false;
            play.setVisibility(View.GONE);
            main.removeCallbacks(startTimeout);
            main.postDelayed(startTimeout, START_TIMEOUT_MS);
            main.post(progressUpdate);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            // The surface callback can run while WindowManager is attaching the dialog.
            main.post(this::playbackFailed);
        }
    }

    private void resizeVideo() {
        int width = viewport.getWidth();
        int height = viewport.getHeight();
        if (width <= 0 || height <= 0 || videoWidth <= 0 || videoHeight <= 0) return;
        double scale = Math.min(width / (double) videoWidth, height / (double) videoHeight);
        int fitWidth = Math.max(1, (int) Math.round(videoWidth * scale));
        int fitHeight = Math.max(1, (int) Math.round(videoHeight * scale));
        if (video.getLayoutParams().width != fitWidth || video.getLayoutParams().height != fitHeight) {
            video.setLayoutParams(new FrameLayout.LayoutParams(fitWidth, fitHeight, Gravity.CENTER));
        }
    }

    private void togglePlayback() {
        if (engine == null) return;
        try {
            if (paused || ended) {
                player.play.invoke(engine);
                ended = false;
                paused = false;
            } else {
                player.pause.invoke(engine);
                paused = true;
            }
            play.setVisibility(paused ? View.VISIBLE : View.GONE);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            playbackFailed();
        }
    }

    private void seekTo(int position) {
        if (engine == null || !seek.isEnabled()) return;
        try {
            player.seekTo.invoke(engine, position, null);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            playbackFailed();
        }
    }

    private void updateProgress() {
        if (engine == null) return;
        try {
            if ((boolean) player.isPrepared.invoke(engine)) {
                main.removeCallbacks(startTimeout);
                int duration = (int) player.getDuration.invoke(engine);
                if (duration > 0) {
                    if (seek.getMax() != duration) seek.setMax(duration);
                    if (!seek.isEnabled()) seek.setEnabled(true);
                    if (!dragging) {
                        int position = ended ? duration : (int) player.getPosition.invoke(engine);
                        seek.setProgress(Math.max(0, Math.min(position, duration)));
                    }
                }
            }
            main.postDelayed(progressUpdate, PROGRESS_INTERVAL_MS);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            playbackFailed();
        }
    }

    private void playbackFailed() {
        if (!active) return;
        active = false;
        if (!isShowing()) {
            releasePlayback();
            return;
        }
        logFailure("play_failed");
        dismiss();
        if (onPlaybackFailure != null && !owner.isFinishing() && !owner.isDestroyed()) {
            onPlaybackFailure.run();
        }
    }

    private void releasePlayback() {
        main.removeCallbacks(progressUpdate);
        main.removeCallbacks(startTimeout);
        dragging = false;
        seek.setEnabled(false);
        Object released = engine;
        engine = null;
        if (released == null) return;
        try {
            player.release.invoke(released);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            logFailure("release_failed");
        }
    }

    private static void logFailure(String event) {
        DouAiLog.event("ai_contacts", "native_video_viewer", event, "source=private_cache");
    }

    private static <T extends View> T requireView(View root, int id, Class<T> type) {
        View view = root.findViewById(id);
        if (!type.isInstance(view)) throw new IllegalStateException("Missing host video view " + id);
        return type.cast(view);
    }

    private static final class PlayerMethods {
        final Constructor<?> constructor;
        final Class<?> listener;
        final Method setListener;
        final Method setSurface;
        final Method setLocalUrl;
        final Method play;
        final Method pause;
        final Method seekTo;
        final Method isPrepared;
        final Method getDuration;
        final Method getPosition;
        final Method release;

        PlayerMethods(ClassLoader loader) throws ReflectiveOperationException {
            Class<?> type = Class.forName("com.ss.ttvideoengine.TTVideoEngine", false, loader);
            listener = Class.forName("com.ss.ttvideoengine.VideoEngineListener", false, loader);
            Class<?> seekCallback = Class.forName("com.ss.ttvideoengine.SeekCompletionListener", false, loader);
            constructor = type.getConstructor(Context.class, int.class);
            setListener = type.getMethod("setListener", listener);
            setSurface = type.getMethod("setSurface", Surface.class);
            setLocalUrl = type.getMethod("setLocalURL", String.class);
            play = type.getMethod("play");
            pause = type.getMethod("pause");
            seekTo = type.getMethod("seekTo", int.class, seekCallback);
            isPrepared = type.getMethod("isPrepared");
            getDuration = type.getMethod("getDuration");
            getPosition = type.getMethod("getCurrentPlaybackTime");
            release = type.getMethod("release");
        }
    }
}
