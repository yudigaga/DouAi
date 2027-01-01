package com.douai.module.feature;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.widget.ListView;
import android.widget.Switch;

import com.douai.module.DouAiModule;
import com.douai.module.config.HostSettingsStore;
import com.douai.module.config.HotUpdatePolicy;
import com.douai.module.config.SettingsRepository;
import com.douai.module.scan.HostAdaptation;
import com.douai.module.scan.HostWorkQueue;
import com.douai.module.ui.HotUpdateSettingsDialog;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;
import org.robolectric.shadows.ShadowLooper;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static com.douai.module.config.HotUpdatePolicy.*;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = 35)
@LooperMode(LooperMode.Mode.PAUSED)
public class HotUpdatePublicationTest {
    private final DouAiModule module = new DouAiModule();
    private final VideoPageEntryHookTest.Harness hooks = new VideoPageEntryHookTest.Harness();
    private final HotUpdateHookTest.Manager manager = new HotUpdateHookTest.Manager();
    private final HotUpdateHookTest.Patch patch = new HotUpdateHookTest.Patch(101, 4);

    @Test public void savedModesReachTheHostBeforeStartupAndAfterSettingsPublication() throws Throwable {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        Context context = new ContextWrapper(activity) {
            @Override public String getPackageName() { return HostAdaptation.TARGET_PACKAGE; }
        };
        List<AlertDialog> dialogs = new ArrayList<>();
        SharedPreferences preferences = context.getSharedPreferences(SettingsRepository.PREFERENCES_NAME, Context.MODE_PRIVATE);
        HostSettingsStore store = new HostSettingsStore(context);
        module.attachFramework(hooks.framework, () -> {});
        field("hostProfile").set(module, HostAdaptation.PROFILE_417);
        field("hostClassLoader").set(module, new ClassLoader(getClass().getClassLoader()) {
            @Override public Class<?> loadClass(String name) throws ClassNotFoundException {
                return switch (name) {
                    case "X.0BNI" -> HotUpdateHookTest.Manager.class;
                    case "X.0BNJ" -> HotUpdateHookTest.PatchTask.class;
                    case "com.bytedance.reparo.model.PatchFetchInfo" -> HotUpdateHookTest.Patch.class;
                    default -> super.loadClass(name);
                };
            }
        });
        HostWorkQueue queue = (HostWorkQueue) field("hostWorkQueue").get(module);
        try {
            store.putString(KEY, BLOCK);
            method("ensureHotUpdates", Context.class).invoke(module, context);
            assertTrue(HotUpdateHook.available(PATCH));
            assertFalse(offered());
            method("registerSettingsListener", SharedPreferences.class).invoke(module, preferences);
            method("updateConfiguration", SharedPreferences.class).invoke(module, preferences);
            settle(queue);
            for (int mode : List.of(0, 1, 2, 3)) {
                HotUpdateSettingsDialog.show(activity, store, false, d -> {
                    dialogs.add((AlertDialog) d);
                    d.show();
                }, ignored -> {});
                AlertDialog dialog = dialogs.get(dialogs.size() - 1);
                dialog.getWindow().getDecorView().findViewWithTag("settings.option.接收方式").performClick();
                ListView choices = dialogs.get(dialogs.size() - 1).getListView();
                choices.performItemClick(choices.getAdapter().getView(mode, null, choices), mode, mode);
                if (mode == 1) {
                    Switch patches = dialog.getWindow().getDecorView().findViewWithTag("settings.toggle.接收全部代码补丁");
                    patches.setChecked(true);
                }
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
                settle(queue);
                assertEquals(List.of(FOLLOW, SELECTED, BLOCK, EXCEPT).get(mode), HotUpdatePolicy.parse(store.getString(KEY, "")).mode);
                assertEquals(mode != 2, offered());
            }
            String id = HotUpdateHook.entries().get(0).id();
            store.putString(KEY, EXCEPT + "\n!" + id);
            settle(queue);
            assertFalse(offered());
            patch.md5 = "b".repeat(32);
            assertTrue(offered());
        } finally {
            for (AlertDialog d : dialogs) d.dismiss();
            method("closeConfigurationPublication").invoke(module);
            Object registration = field("configurationPublicationRegistration").get(module);
            if (registration instanceof AutoCloseable closeable) closeable.close();
            Object listener = field("settingsListener").get(module);
            if (listener != null) preferences.unregisterOnSharedPreferenceChangeListener(
                    (SharedPreferences.OnSharedPreferenceChangeListener) listener);
            if (field("hotUpdates").get(module) instanceof HotUpdateHook hook) hook.close();
            queue.close();
            activity.finish();
        }
    }

    private boolean offered() throws Throwable {
        Object result = hooks.invoke(manager.getClass().getMethod("LJ", List.class), manager, List.of(patch));
        return !((List<?>) result).isEmpty();
    }

    private static void settle(HostWorkQueue queue) throws Exception {
        ShadowLooper.idleMainLooper();
        queue.submit(() -> {}).get(5, TimeUnit.SECONDS);
        ShadowLooper.idleMainLooper();
    }

    private static Field field(String name) throws Exception {
        Field field = DouAiModule.class.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private static Method method(String name, Class<?>... types) throws Exception {
        Method method = DouAiModule.class.getDeclaredMethod(name, types);
        method.setAccessible(true);
        return method;
    }
}
