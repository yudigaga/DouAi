package com.douai.module.feature;

import android.app.Dialog;
import android.graphics.Rect;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.TouchDelegate;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import com.douai.module.scan.HostAdaptation;
import com.ss.android.ugc.aweme.comment.widget.CommentNestedLayout;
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
    public static final class PageSearch {
        public FrameLayout e;
        public ImageView f;
        public String g;
    }

    @Test public void feedLoupeTracksTheFirstDrawNativeResetsAndLiveThemeChanges() throws Throwable {
        HostAdaptation.Profile previous = HostAdaptation.currentProfile();
        HostAdaptation.setCurrentProfile(HostAdaptation.PROFILE_417);
        try (LiquidGlassClearanceControllerTest.Scene scene = new LiquidGlassClearanceControllerTest.Scene(false, false)) {
            scene.lifecycle.visible();
            scene.enable(false);
            ArrayList<String> logs = new ArrayList<>();
            XposedInterface.Hooker hook = LiquidGlassWindowHooks.commentLoupe(scene.controller, PageSearch.class, logs::add);
            FrameLayout root = new FrameLayout(scene.activity);
            root.setId(0x7f0a1cfb);
            CommentNestedLayout nested = new CommentNestedLayout(scene.activity);
            nested.setId(0x7f0a795e);
            root.addView(nested, new FrameLayout.LayoutParams(-1, 480, Gravity.BOTTOM));
            FrameLayout sheet = new FrameLayout(scene.activity);
            sheet.setId(0x7f0a41d5);
            nested.addView(sheet, -1, -1);
            PageSearch page = new PageSearch();
            page.g = "feed";
            page.e = new FrameLayout(scene.activity);
            page.e.setId(0x7f0a2483);
            page.f = new ImageView(scene.activity);
            page.f.setId(0x7f0a2528);
            bind(hook, page);
            page.e.addView(page.f);
            int[] taps = new int[2];
            root.setOnClickListener(view -> taps[0]++);
            page.e.setOnClickListener(view -> taps[1]++);
            root.addView(page.e, new FrameLayout.LayoutParams(48, 48));
            root.setTouchDelegate(new TouchDelegate(new Rect(0, 0, 56, 48), page.e) {
                @Override public boolean onTouchEvent(MotionEvent event) {
                    return page.e.isShown() && super.onTouchEvent(event);
                }
            });
            bind(hook, page);
            scene.root.addView(root, new FrameLayout.LayoutParams(-1, -1));
            scene.layout();
            View decor = scene.activity.getWindow().getDecorView();
            decor.getViewTreeObserver().dispatchOnPreDraw();
            assertEquals(1, logs.stream().filter(line -> line.contains("comment_loupe=unmatched_feed")).count());
            assertEquals(View.INVISIBLE, page.e.getVisibility());
            assertFalse(page.e.isClickable());
            tap(root, 52, 24);
            assertArrayEquals(new int[]{1, 0}, taps);
            for (int i = 0; i < 3; i++) {
                page.e.setVisibility(View.VISIBLE);
                page.e.setClickable(true);
                page.f.setImageResource(android.R.drawable.ic_menu_search);
                decor.getViewTreeObserver().dispatchOnPreDraw();
                assertEquals(View.INVISIBLE, page.e.getVisibility());
                assertFalse(page.e.isClickable());
            }
            scene.controller.setOptions(LiquidGlassClearanceControllerTest.Scene.options(false, false));
            assertEquals(View.VISIBLE, page.e.getVisibility());
            assertTrue(page.e.isClickable());
            tap(root, 52, 24);
            assertArrayEquals(new int[]{1, 1}, taps);
            bind(hook, page);
            scene.controller.setOptions(LiquidGlassClearanceControllerTest.Scene.options(true, false));
            assertEquals(View.INVISIBLE, page.e.getVisibility());
            for (String source : new String[]{"personal_comment", "personal_comment_visitor"}) {
                page.g = source;
                bind(hook, page);
                decor.getViewTreeObserver().dispatchOnPreDraw();
                assertEquals(View.VISIBLE, page.e.getVisibility());
                page.g = "feed";
                bind(hook, page);
                decor.getViewTreeObserver().dispatchOnPreDraw();
                assertEquals(View.INVISIBLE, page.e.getVisibility());
            }
            page.f.setId(View.NO_ID);
            decor.getViewTreeObserver().dispatchOnPreDraw();
            assertEquals(View.VISIBLE, page.e.getVisibility());
            page.f.setId(0x7f0a2528);
            decor.getViewTreeObserver().dispatchOnPreDraw();
            page.e.setVisibility(View.GONE);
            decor.getViewTreeObserver().dispatchOnPreDraw();
            scene.controller.setOptions(LiquidGlassClearanceControllerTest.Scene.options(false, false));
            assertEquals(View.GONE, page.e.getVisibility());
            assertEquals(1, scene.logs.stream().filter(line -> line.contains("comment_loupe=masked_feed")).count());
        } finally {HostAdaptation.setCurrentProfile(previous);}
    }

    private void bind(XposedInterface.Hooker hook, PageSearch page) throws Throwable {
        int[] calls = new int[1];
        XposedInterface.Chain chain = (XposedInterface.Chain) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[]{XposedInterface.Chain.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "proceed" -> {calls[0]++; yield null;}
                    case "getThisObject" -> page;
                    default -> throw new AssertionError(method);
                });
        assertNull(hook.intercept(chain));
        assertEquals(1, calls[0]);
    }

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
