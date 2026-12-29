package com.douai.module.feature;

import android.app.Dialog;
import android.graphics.Rect;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import com.ss.android.ugc.aweme.o.seekbar.views.touch.ProTouchDelegateFrameLayout;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

/** Registration contracts only; the fake framework does not execute real LSPosed callbacks. */
@RunWith(RobolectricTestRunner.class)
@Config(manifest=Config.NONE,sdk=35)
public class LiquidGlassNativeRoutingHookTest {
    @Test public void expandedActionParentsLeaveTheVideoTappableAndKeepTheirChildren() throws Throwable {
        try (LiquidGlassClearanceControllerTest.Scene scene = new LiquidGlassClearanceControllerTest.Scene(false, false)) {
            scene.controller = new LiquidGlassController(scene.activity,
                    LiquidGlassClearanceControllerTest.Scene.options(true, false), ignored -> {});
            XposedInterface.Hooker hook = LiquidGlassWindowHooks.rightActionExpansion(scene.controller, ignored -> {});
            FrameLayout root = new FrameLayout(scene.activity);
            View video = new View(scene.activity);
            root.addView(video, new FrameLayout.LayoutParams(-1, -1));
            FrameLayout parent = new FrameLayout(scene.activity);
            root.addView(parent, new FrameLayout.LayoutParams(530, 240, Gravity.RIGHT));
            int[] taps = new int[3];
            video.setOnClickListener(v -> taps[0]++);
            for (int i = 0; i < 2; i++) {
                View child = new View(scene.activity);
                int index = i + 1;
                child.setOnClickListener(v -> taps[index]++);
                parent.addView(child, new FrameLayout.LayoutParams(229, 120,
                        Gravity.RIGHT | (i == 0 ? Gravity.TOP : Gravity.BOTTOM)));
            }
            scene.activity.setContentView(root);
            for (int id : new int[]{0x7f0a3039, 0x7f0a258e, 0x7f0a204e, 0x7f0aa884}) {
                parent.setId(id);
                parent.setOnClickListener(v -> fail("Expanded parent received the tap"));
                if (!expansion(hook, true)) {
                    parent.setOnClickListener(null);
                    parent.setClickable(false);
                }
                tap(root, 1080, 60);
                tap(root, 1328, 60);
                tap(root, 1328, 180);
            }
            assertArrayEquals(new int[]{4, 4, 4}, taps);
            scene.controller.setOptions(LiquidGlassClearanceControllerTest.Scene.options(false, false));
            assertTrue(expansion(hook, true));
            assertFalse(expansion(hook, false));
        }
    }

    private boolean expansion(XposedInterface.Hooker hook, boolean original) throws Throwable {
        XposedInterface.Chain chain = (XposedInterface.Chain) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[]{XposedInterface.Chain.class}, (proxy, method, args) -> {
                    assertEquals("proceed", method.getName());
                    return original;
                });
        return (boolean) hook.intercept(chain);
    }

    private static void tap(View root, int x, int y) {
        root.measure(View.MeasureSpec.makeMeasureSpec(1440, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(240, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, 1440, 240);
        for (int action : new int[]{MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP}) {
            MotionEvent event = MotionEvent.obtain(1, 2, action, x, y, 0);
            try { assertTrue(root.dispatchTouchEvent(event)); }
            finally { event.recycle(); }
        }
        org.robolectric.shadows.ShadowLooper.shadowMainLooper().idle();
    }

    @Test public void bothExactNativeHooksAreInstalledBeforeCompactRoutingIsEnabled() throws Exception {
        try(LiquidGlassClearanceControllerTest.Scene scene=new LiquidGlassClearanceControllerTest.Scene(false,false)) {
            scene.controller=new LiquidGlassController(scene.activity,
                    LiquidGlassClearanceControllerTest.Scene.options(true,false),ignored->{});
            Framework framework=new Framework();
            assertFalse(WindowProgressTouchBridge.isRoutingAvailable());
            try(LiquidGlassWindowHooks hooks=new LiquidGlassWindowHooks(framework.api(),scene.controller,getClass().getClassLoader(),ignored->{})) {
                assertTrue(framework.active.containsKey(nativeDispatch()));
                assertTrue(framework.active.containsKey(nativeBounds()));
                assertTrue(WindowProgressTouchBridge.isRoutingAvailable());
            }
            assertFalse(WindowProgressTouchBridge.isRoutingAvailable());assertTrue(framework.active.isEmpty());
        }
    }

    @Test public void eitherNativeRegistrationFailureRetainsOrdinaryWindowHooksAndFullTouchPolicy() throws Exception {
        for(Method rejected:new Method[]{nativeDispatch(),nativeBounds()})
            try(LiquidGlassClearanceControllerTest.Scene scene=new LiquidGlassClearanceControllerTest.Scene(false,false)) {
                scene.controller=new LiquidGlassController(scene.activity,
                        LiquidGlassClearanceControllerTest.Scene.options(true,false),ignored->{});
                Framework framework=new Framework();framework.rejected=rejected;
                ArrayList<String> logs=new ArrayList<>();
                try(LiquidGlassWindowHooks hooks=new LiquidGlassWindowHooks(framework.api(),scene.controller,getClass().getClassLoader(),logs::add)) {
                    assertFalse("Partial interception must not enable compact geometry",WindowProgressTouchBridge.isRoutingAvailable());
                    assertFalse(framework.active.containsKey(nativeDispatch()));
                    assertFalse(framework.active.containsKey(nativeBounds()));
                    assertTrue("Optional routing failure must retain the original window hooks",
                            framework.active.containsKey(Dialog.class.getDeclaredMethod("show")));
                    assertTrue(logs.toString(),logs.stream().anyMatch(line->line.contains("native_touch_routing_unavailable=")));
                }
                assertTrue(framework.active.isEmpty());assertFalse(WindowProgressTouchBridge.isRoutingAvailable());
            }
    }

    private static Method nativeDispatch() throws Exception {
        return ProTouchDelegateFrameLayout.class.getDeclaredMethod("dispatchTouchEvent",MotionEvent.class);
    }
    private Method nativeBounds() throws Exception {
        Method method=Class.forName("X.1R6X",false,getClass().getClassLoader()).getDeclaredMethod("getDelegateBound");
        assertEquals(Rect.class,method.getReturnType());return method;
    }
    private static final class Framework {
        final Map<Method,XposedInterface.Hooker> active=new HashMap<>();
        Method rejected;
        XposedInterface api() {
            return (XposedInterface)Proxy.newProxyInstance(getClass().getClassLoader(),new Class<?>[]{XposedInterface.class},
                    (proxy,method,args)->method.getName().equals("hook")?builder((Method)args[0]):null);
        }
        private XposedInterface.HookBuilder builder(Method target) {
            return (XposedInterface.HookBuilder)Proxy.newProxyInstance(getClass().getClassLoader(),
                    new Class<?>[]{XposedInterface.HookBuilder.class},(proxy,method,args)->{
                        if(!method.getName().equals("intercept"))return proxy;
                        if(target.equals(rejected))throw new IllegalStateException("fixture native hook failure");
                        active.put(target,(XposedInterface.Hooker)args[0]);
                        return Proxy.newProxyInstance(getClass().getClassLoader(),new Class<?>[]{XposedInterface.HookHandle.class},
                                (handle,operation,values)->{if(operation.getName().equals("unhook"))active.remove(target);return null;});
                    });
        }
    }
}
