package com.douai.module.ui;

import android.app.Activity;
import android.app.Application;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Window;
import android.view.WindowManager;

import com.douai.module.diagnostics.DouAiLog;
import com.douai.module.feature.ChatImage;
import com.douai.module.scan.HostAdaptation;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

/** Opens the host's read-only image gallery using private copies of one message's attachments. */
final class HostAiImageViewer {
    private static final String ACTIVITY = "com.bytedance.bdp.bdpplatform.service.image.PreviewImageActivity";
    private static final String LAUNCH_EXTRA = "com.douai.module.ai_image_viewer.launch";
    private static final String CACHE_PREFIX = "preview-";
    private static final long CACHE_RETENTION_MS = TimeUnit.DAYS.toMillis(1);
    private static final long ACTIVITY_START_TIMEOUT_MS = TimeUnit.MINUTES.toMillis(2);
    // The host file decoder does not downsample. Oversized images can still use the local sampled viewer.
    private static final int MAX_NATIVE_EDGE = 4096;
    private static final long MAX_NATIVE_PIXELS = 8L * 1024 * 1024;
    private static final int MAX_GALLERY_IMAGES = 4;
    private static final long MAX_GALLERY_PIXELS = 12L * 1024 * 1024;
    private static final long MAX_GALLERY_BYTES = 2L * ChatImage.MAX_BYTES;

    private HostAiImageViewer() { }

    static boolean open(Activity owner, ChatImage image, ExecutorService worker,
                        BooleanSupplier stillValid, Runnable fallback) {
        return image != null && open(owner, List.of(image), 0, worker, stillValid, fallback);
    }

    static boolean open(Activity owner, List<ChatImage> images, int selectedIndex, ExecutorService worker,
                        BooleanSupplier stillValid, Runnable fallback) {
        if (Looper.myLooper() != Looper.getMainLooper() || owner == null || images == null
                || selectedIndex < 0 || selectedIndex >= images.size() || images.get(selectedIndex) == null
                || HostAdaptation.currentProfile() != HostAdaptation.PROFILE_413
                || !HostAdaptation.TARGET_PACKAGE.equals(owner.getPackageName()) || !hasSameProcessActivity(owner)) return false;
        try {
            List<ChatImage> gallery = images.size() <= MAX_GALLERY_IMAGES
                    ? new ArrayList<>(images) : List.of(images.get(selectedIndex));
            int galleryIndex = gallery.size() == 1 ? 0 : selectedIndex;
            File directory = new File(owner.getCacheDir(), "douai-ai-image-viewer");
            Handler main = new Handler(Looper.getMainLooper());
            ClassLoader loader = owner.getClassLoader();
            worker.submit(() -> {
                StagedPreview staged;
                try {
                    if (!hasImageExecutor(loader)) {
                        main.post(() -> fallbackIfCurrent(owner, stillValid, fallback));
                        return;
                    }
                    staged = stagePreview(directory, gallery, galleryIndex);
                } catch (IOException | ReflectiveOperationException | RuntimeException | LinkageError | OutOfMemoryError unavailable) {
                    main.post(() -> fallbackIfCurrent(owner, stillValid, fallback));
                    return;
                }
                if (!main.post(() -> launch(owner, staged, main, stillValid, fallback))) deleteFiles(staged.files());
            });
            return true;
        } catch (RuntimeException unavailable) { return false; }
    }

    private static boolean hasSameProcessActivity(Activity owner) {
        try {
            PackageManager packageManager = owner.getPackageManager();
            ActivityInfo activity = packageManager.getActivityInfo(component(), 0);
            ActivityInfo current = packageManager.getActivityInfo(owner.getComponentName(), 0);
            if (!activity.enabled || !Objects.equals(current.processName, activity.processName)) return false;
            return Activity.class.isAssignableFrom(Class.forName(ACTIVITY, false, owner.getClassLoader()));
        } catch (PackageManager.NameNotFoundException | ClassNotFoundException | RuntimeException | LinkageError unavailable) {
            return false;
        }
    }

    private static boolean hasImageExecutor(ClassLoader loader) throws ReflectiveOperationException {
        // BdpManager can return a no-op proxy before the host thread service is available.
        Class<?> manager = Class.forName("com.bytedance.bdp.bdpbase.manager.BdpManager", false, loader);
        Class<?> worker = Class.forName("com.bytedance.bdp.serviceapi.defaults.thread.BdpThreadService", false, loader);
        Object instance = manager.getMethod("getInst").invoke(null);
        if (instance == null) return false;
        Object service = manager.getMethod("getService", Class.class).invoke(instance, worker);
        return worker.isInstance(service)
                && worker.getMethod("getIoExecutorService").invoke(service) instanceof ExecutorService executor
                && !executor.isShutdown();
    }

    private static StagedPreview stagePreview(File directory, List<ChatImage> images, int selectedIndex) throws IOException {
        prepareCache(directory);
        StagedImage selected = stage(directory, images.get(selectedIndex), MAX_NATIVE_PIXELS);
        StagedPreview single = new StagedPreview(List.of(selected.file()), 0);
        if (images.size() == 1) return single;
        long totalBytes = 0;
        for (ChatImage image : images) {
            if (image == null) return single;
            totalBytes += image.sizeBytes();
        }
        if (totalBytes > MAX_GALLERY_BYTES) return single;

        File[] files = new File[images.size()];
        files[selectedIndex] = selected.file();
        boolean complete = false;
        try {
            long remainingPixels = MAX_GALLERY_PIXELS - selected.pixels();
            for (int index = 0; index < images.size(); index++) {
                if (index == selectedIndex) continue;
                StagedImage image = stage(directory, images.get(index), Math.min(remainingPixels, MAX_NATIVE_PIXELS));
                files[index] = image.file();
                remainingPixels -= image.pixels();
            }
            StagedPreview gallery = new StagedPreview(List.of(files), selectedIndex);
            complete = true;
            return gallery;
        } catch (IOException | RuntimeException | OutOfMemoryError unavailable) {
            if (Thread.currentThread().isInterrupted()) {
                selected.file().delete();
                throw unavailable;
            }
            return single;
        } finally {
            if (!complete) {
                for (int index = 0; index < files.length; index++) {
                    if (index != selectedIndex && files[index] != null) files[index].delete();
                }
            }
        }
    }

    private static void prepareCache(File directory) throws IOException {
        if (Thread.currentThread().isInterrupted()) throw new IOException("Preview cancelled");
        if (!directory.isDirectory() && !directory.mkdirs() && !directory.isDirectory())
            throw new IOException("Image preview cache unavailable");
        File[] expired = directory.listFiles((parent, name) -> name.startsWith(CACHE_PREFIX));
        if (expired != null) {
            long cutoff = System.currentTimeMillis() - CACHE_RETENTION_MS;
            for (File file : expired) if (file.isFile() && file.lastModified() < cutoff) file.delete();
        }
    }

    private static StagedImage stage(File directory, ChatImage image, long pixelBudget) throws IOException {
        if (Thread.currentThread().isInterrupted()) throw new IOException("Preview cancelled");
        byte[] content = Base64.getDecoder().decode(image.base64Data);
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(content, 0, content.length, options);
        long pixels = (long) options.outWidth * options.outHeight;
        if (options.outWidth <= 0 || options.outHeight <= 0 || options.outWidth > MAX_NATIVE_EDGE
                || options.outHeight > MAX_NATIVE_EDGE || pixels > pixelBudget) {
            throw new IOException("Image exceeds the native viewer decode budget");
        }
        String suffix = switch (image.mimeType) {
            case "image/png" -> ".png";
            case "image/gif" -> ".gif";
            case "image/webp" -> ".webp";
            default -> ".jpg";
        };
        File file = File.createTempFile(CACHE_PREFIX, suffix, directory);
        boolean complete = false;
        try {
            try (FileOutputStream output = new FileOutputStream(file)) { output.write(content); }
            if (Thread.currentThread().isInterrupted()) throw new IOException("Preview cancelled");
            StagedImage staged = new StagedImage(file, pixels);
            complete = true;
            return staged;
        } finally {
            if (!complete) file.delete();
        }
    }

    private static void launch(Activity owner, StagedPreview staged, Handler main, BooleanSupplier stillValid, Runnable fallback) {
        if (!current(owner, stillValid)) { deleteFiles(staged.files()); return; }
        PreviewLease lease = new PreviewLease(owner.getApplication(), main, staged.files(), UUID.randomUUID().toString());
        try {
            lease.register();
            owner.startActivity(previewIntent(staged.files(), staged.selectedIndex(), lease.marker));
        } catch (RuntimeException | LinkageError unavailable) {
            lease.close();
            fallbackIfCurrent(owner, stillValid, fallback);
            return;
        }
        DouAiLog.event("ai_contacts", "native_image_viewer", "launch_requested", "source=private_cache");
    }

    private static ComponentName component() { return new ComponentName(HostAdaptation.TARGET_PACKAGE, ACTIVITY); }

    static Intent previewIntent(List<File> files, int selectedIndex, String marker) {
        ArrayList<String> images = new ArrayList<>(files.size());
        for (File file : files) images.add(Uri.fromFile(file).toString());
        return new Intent().setComponent(component())
                .putStringArrayListExtra("images", images)
                .putExtra("selectedIndex", selectedIndex).putExtra(LAUNCH_EXTRA, marker);
    }

    private static boolean current(Activity owner, BooleanSupplier stillValid) {
        return !owner.isFinishing() && !owner.isDestroyed() && stillValid.getAsBoolean();
    }

    private static void fallbackIfCurrent(Activity owner, BooleanSupplier stillValid, Runnable fallback) {
        if (current(owner, stillValid)) fallback.run();
    }

    private static void deleteFiles(List<File> files) {
        for (File file : files) file.delete();
    }

    private record StagedImage(File file, long pixels) { }
    private record StagedPreview(List<File> files, int selectedIndex) { }

    private static final class PreviewLease implements Application.ActivityLifecycleCallbacks {
        private final Application application;
        private final Handler handler;
        private final List<File> files;
        private final String marker;
        private final Runnable timeout = this::close;
        private boolean registered;

        PreviewLease(Application application, Handler handler, List<File> files, String marker) {
            this.application = application;
            this.handler = handler;
            this.files = files;
            this.marker = marker;
        }

        void register() {
            application.registerActivityLifecycleCallbacks(this);
            registered = true;
            handler.postDelayed(timeout, ACTIVITY_START_TIMEOUT_MS);
        }

        void close() {
            handler.removeCallbacks(timeout);
            if (registered) {
                application.unregisterActivityLifecycleCallbacks(this);
                registered = false;
            }
            deleteFiles(files);
        }

        private boolean matches(Activity activity) {
            if (!ACTIVITY.equals(activity.getClass().getName())) return false;
            try { return activity.getIntent() != null && marker.equals(activity.getIntent().getStringExtra(LAUNCH_EXTRA)); }
            catch (RuntimeException unavailable) { return false; }
        }

        @Override public void onActivityCreated(Activity activity, Bundle savedState) {
            if (!matches(activity)) return;
            handler.removeCallbacks(timeout);
            Window window = activity.getWindow();
            if (window != null) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        }

        @Override public void onActivityDestroyed(Activity activity) {
            if (matches(activity) && !activity.isChangingConfigurations()) close();
        }

        @Override public void onActivityStarted(Activity activity) { }
        @Override public void onActivityResumed(Activity activity) { }
        @Override public void onActivityPaused(Activity activity) { }
        @Override public void onActivityStopped(Activity activity) { }
        @Override public void onActivitySaveInstanceState(Activity activity, Bundle outState) { }
    }
}
