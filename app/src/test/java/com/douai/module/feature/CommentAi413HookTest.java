package com.douai.module.feature;

import android.app.Activity;
import android.app.Dialog;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.TextView;

import com.douai.module.config.AiModelConfig;
import com.douai.module.config.AiModelSettings;
import com.douai.module.config.CommentAiSettings;
import com.douai.module.config.LocalOptions;
import com.douai.module.scan.HostAdaptation;

import io.github.libxposed.api.XposedInterface;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import okhttp3.mockwebserver.SocketPolicy;

import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowLooper;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(manifest = Config.NONE, sdk = 35) @LooperMode(LooperMode.Mode.PAUSED)
public class CommentAi413HookTest {
    @Test public void registeredRequestUsesTheHostPageAndPrefillsWithoutSendingUntilClicked() throws Throwable {
        try (Fixture f = new Fixture()) {
            f.createPage();
            f.attachComposerChild();
            Dialog previousDialog = ShadowDialog.getLatestDialog();
            f.composer.scene = "homepage_square";
            f.request();
            assertEquals(1, f.manager.originalRequests);
            assertNull(f.root.findViewWithTag("comment.ai.413.panel"));
            assertTrue(f.content.isShown());

            f.composer.scene = CommentAi413Hook.SCENE;
            f.request();
            assertEquals(1, f.manager.originalRequests);
            View panel = f.control("comment.ai.413.panel");
            assertSame(f.root, panel.getParent());
            assertFalse(f.content.isShown());
            assertSame(previousDialog, ShadowDialog.getLatestDialog());
            Object session = field(f.hook, "session");
            EditText question = f.control("comment.ai.413.question");
            assertEquals("概括这个视频", question.getText().toString());
            assertNull(field(session, "round"));
            assertEquals(0, f.server.getRequestCount());

            f.server.enqueue(new MockResponse().setBody("{\"choices\":[{\"message\":{\"content\":\"测试总结\"}}]}"));
            View send = f.control("comment.ai.413.send");
            assertTrue(send.performClick());
            RecordedRequest request = f.server.takeRequest(5, TimeUnit.SECONDS);
            assertNotNull(request);
            assertEquals("/v1/chat/completions", request.getPath());
            assertTrue(request.getBody().readUtf8().contains("概括这个视频"));
            f.awaitAnswer("测试总结");
            assertTrue(send.isEnabled());
            assertSame(previousDialog, ShadowDialog.getLatestDialog());
            ShadowLooper.getShadowMainLooper().idleFor(Duration.ofMillis(400));
            assertSame(panel, f.root.findViewWithTag("comment.ai.413.panel"));
            f.request();
            assertEquals(1, f.manager.originalRequests);
            assertSame(panel, f.root.findViewWithTag("comment.ai.413.panel"));
            assertSame(session, field(f.hook, "session"));

            assertTrue(f.control("comment.ai.413.back").performClick());
            f.assertHostPageRestored();
            assertEquals(1, f.server.getRequestCount());
        }
    }

    @Test public void explicitEntryReservesSpaceCancelsOnWorkChangeAndRestoresHostLayout() throws Throwable {
        try (Fixture f = new Fixture()) {
            f.createPage();
            Dialog previousDialog = ShadowDialog.getLatestDialog();
            View opener = f.control("comment.ai.413.open");
            assertEquals(2, f.root.getChildCount());
            assertTrue(f.topMargin() > 7);
            assertTrue(opener.performClick());
            ShadowLooper.idleMainLooper();
            Object session = field(f.hook, "session");
            View panel = f.control("comment.ai.413.panel");
            assertSame(f.root, panel.getParent());
            assertSame(previousDialog, ShadowDialog.getLatestDialog());
            EditText question = f.control("comment.ai.413.question");
            assertEquals("总结这条内容", question.getText().toString());
            assertEquals(0, f.server.getRequestCount());

            f.server.enqueue(new MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE));
            assertTrue(f.control("comment.ai.413.send").performClick());
            assertNotNull(f.server.takeRequest(5, TimeUnit.SECONDS));
            Object round = field(session, "round");
            Future<?> work = (Future<?>) field(round, "work");
            f.wrapper.a = new Work("work-2");
            ShadowLooper.getShadowMainLooper().idleFor(Duration.ofMillis(400));
            f.assertHostPageRestored();
            assertNull(panel.getParent());
            assertTrue(work.isCancelled());

            assertTrue(opener.performClick());
            ShadowLooper.idleMainLooper();
            Object next = field(f.hook, "session");
            assertEquals("work-2", field(next, "workId"));
            f.fire(f.wrapper, "I1", new Class<?>[]{Activity.class, String.class}, f.activity, "关闭");
            f.assertHostPageRestored();
            assertEquals(1, f.wrapper.nativeDismissals);
            f.fire(f.wrapper, "onDestroyView", new Class<?>[0]);
            assertNull(f.root.findViewWithTag("comment.ai.413.open"));
            assertEquals(7, f.topMargin());
            assertSame(previousDialog, ShadowDialog.getLatestDialog());
        }
    }

    @Test public void unrecognizedLayoutPreservesTheHostRequest() throws Throwable {
        try (Fixture f = new Fixture()) {
            Dialog previousDialog = ShadowDialog.getLatestDialog();
            f.root.setId(View.NO_ID);
            f.createPage();
            f.request();
            assertEquals(1, f.manager.originalRequests);
            f.assertHostPageRestored();
            assertNull(f.root.findViewWithTag("comment.ai.413.open"));
            assertSame(previousDialog, ShadowDialog.getLatestDialog());
            assertEquals(0, f.server.getRequestCount());
        }
    }

    @Test public void relatedVideosExpandInsideTheSameAnalysisPage() throws Throwable {
        AtomicInteger searches = new AtomicInteger();
        DouyinSearch search = (query, limit) -> new DouyinSearch.Request() {
            @Override public DouyinSearch.Result run(long deadlineNanos) {
                assertEquals("测试查询", query);
                searches.incrementAndGet();
                return new DouyinSearch.Result(query, List.of(
                        new DouyinSearch.Item("1056", "相关作品样例", "作者", "", "")));
            }

            @Override public void cancel() { }
        };
        try (Fixture f = new Fixture(search)) {
            f.createPage();
            Dialog previousDialog = ShadowDialog.getLatestDialog();
            f.request();
            f.server.enqueue(new MockResponse().setBody("""
                    {"choices":[{"index":0,"finish_reason":"tool_calls","message":{"role":"assistant",
                    "content":null,"tool_calls":[{"id":"search-1","type":"function","function":
                    {"name":"douyin_search","arguments":"{\\"query\\":\\"测试查询\\"}"}}]}}]}
                    """));
            f.server.enqueue(new MockResponse().setBody("""
                    {"choices":[{"index":0,"finish_reason":"stop",
                    "message":{"role":"assistant","content":"找到相关作品"}}]}
                    """));
            assertTrue(f.control("comment.ai.413.send").performClick());
            assertNotNull(f.server.takeRequest(5, TimeUnit.SECONDS));
            RecordedRequest followUp = f.server.takeRequest(5, TimeUnit.SECONDS);
            assertNotNull(followUp);
            assertTrue(followUp.getBody().readUtf8().contains("相关作品样例"));
            f.awaitAnswer("找到相关作品");
            assertEquals(1, searches.get());

            View panel = f.control("comment.ai.413.panel");
            View results = f.control("comment.ai.413.videos");
            assertTrue(results.isShown());
            assertTrue(results.performClick());
            ShadowLooper.idleMainLooper();
            ViewGroup videos = panel.findViewWithTag("comment.ai.413.video_list");
            assertNotNull(videos);
            assertTrue(videos.isShown());
            ArrayList<View> matches = new ArrayList<>();
            videos.findViewsWithText(matches, "相关作品样例", View.FIND_VIEWS_WITH_TEXT);
            assertFalse(matches.isEmpty());
            assertSame(previousDialog, ShadowDialog.getLatestDialog());
            assertEquals(2, f.server.getRequestCount());
        }
    }

    public static class Fragment {
        final Activity activity;
        final View root;
        final Fragment parent;
        Fragment(Activity activity, View root) { this(activity, root, null); }
        Fragment(Activity activity, View root, Fragment parent) {
            this.activity = activity;
            this.root = root;
            this.parent = parent;
        }
        public Activity getActivity() { return activity; }
        public View getView() { return root; }
        public boolean isResumed() { return true; }
        public Fragment getParentFragment() { return parent; }
    }

    public static class Panel extends Fragment {
        public Work a = new Work("work-1");
        Panel(Activity activity, View root) { super(activity, root); }
    }

    public static final class Wrapper extends Panel {
        int nativeDismissals;
        Wrapper(Activity activity, FrameLayout root) { super(activity, root); }
        public void onViewCreated(View view, Bundle state) { }
        public void onDestroyView() { }
        public void I1(Activity owner, String reason) { nativeDismissals++; }
        public void setUserVisibleHint(boolean visible) { }
        public void LLLJ(Page page, boolean changed) { }
    }

    public static final class Page { }

    public static final class Work {
        final String aid;
        public String desc = "当前作品文本";
        Work(String aid) { this.aid = aid; }
        public String getAid() { return aid; }
    }

    public interface Arch { }

    public static final class Composer implements Arch {
        final Wrapper wrapper;
        Fragment analysisFragment;
        String scene = CommentAi413Hook.SCENE;
        Composer(Wrapper wrapper) {
            this.wrapper = wrapper;
            analysisFragment = wrapper;
        }
        public Fragment LJIIL() { return analysisFragment; }
        public Object LIZJ(Class<?> type) { return wrapper.a; }
    }

    public static final class Scene {
        public static String LIZ(Arch arch) { return ((Composer) arch).scene; }
    }

    public static final class Parameter { public String LIZ = "概括这个视频"; }

    public static final class Manager {
        public Arch LIZIZ;
        int originalRequests;
        public void LIZIZ(Parameter request) { originalRequests++; }
    }

    private static Class<?> resolve(String name) throws ClassNotFoundException {
        return switch (name) {
            case "X.0O6Z" -> Manager.class;
            case "X.0O5f" -> Parameter.class;
            case "X.0Oti" -> Scene.class;
            case "X.0fjv" -> Page.class;
            case "com.ss.android.ugc.aweme.c2page.common.newarchitecture.context.IC2ArchContext" -> Arch.class;
            case "com.ss.android.ugc.aweme.c2page.impl.newarchitecture.C2ComposerImpl" -> Composer.class;
            case "androidx.fragment.app.Fragment" -> Fragment.class;
            case "androidx.fragment.app.FragmentActivity" -> Activity.class;
            case "com.ss.android.ugc.aweme.comment.aianalysis.AIAnalysisWrapperFragmentV2" -> Wrapper.class;
            case "com.ss.android.ugc.aweme.feed.model.Aweme" -> Work.class;
            default -> throw new ClassNotFoundException(name);
        };
    }

    private static Object field(Object value, String name) throws Exception {
        assertNotNull(value);
        Field field = value.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(value);
    }

    private static <T> T proxy(Class<T> type, InvocationHandler handler) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, handler));
    }

    private static final class Fixture implements AutoCloseable {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final FrameLayout root = new FrameLayout(activity);
        final FrameLayout content = new FrameLayout(activity);
        final Wrapper wrapper = new Wrapper(activity, root);
        final Composer composer = new Composer(wrapper);
        final Manager manager = new Manager();
        final Map<Method, XposedInterface.Hooker> hooks = new HashMap<>();
        final MockWebServer server = new MockWebServer();
        final HostAdaptation.Profile oldProfile = HostAdaptation.currentProfile();
        final NativeFollowLists follow = new NativeFollowLists(() -> new NativeFollowLists.Account("11", ""),
                (kind, query) -> { throw new AssertionError("unexpected relationship request"); }, null);
        final Field activeFollow = HostTargets.field(NativeFollowLists.class, "active");
        final Object previousFollow = activeFollow.get(null);
        final CommentAi413Hook hook;

        Fixture() throws Exception { this(null); }

        Fixture(DouyinSearch search) throws Exception {
            root.setId(0x7f0a117c);
            content.setId(0x7f0a117b);
            FrameLayout.LayoutParams layout = new FrameLayout.LayoutParams(-1, -1);
            layout.topMargin = 7;
            root.addView(content, layout);
            activity.setContentView(root);
            assertTrue(root.isAttachedToWindow());
            manager.LIZIZ = composer;
            activeFollow.set(null, follow);
            NativeFollowLists.currentAccountUid();
            HostAdaptation.setCurrentProfile(HostAdaptation.PROFILE_413);
            server.start();
            AiModelConfig config = AiModelConfig.fromJson(new JSONObject().put("id", "fixture")
                    .put("name", "测试模型").put("provider", "test").put("protocol", AiModelConfig.CHAT)
                    .put("apiEndpoint", server.url("/v1").toString()).put("modelName", "test-model")
                    .put("apiKey", "fixture").put("allowInsecureHttp", true));
            AiModelSettings settings = new AiModelSettings(List.of(config), config.id);
            XposedInterface framework = proxy(XposedInterface.class, (object, method, args) -> {
                if (!method.getName().equals("hook")) return null;
                Method target = (Method) args[0];
                return proxy(XposedInterface.HookBuilder.class, (builder, operation, parameters) -> {
                    if (!operation.getName().equals("intercept")) return builder;
                    hooks.put(target, (XposedInterface.Hooker) parameters[0]);
                    return proxy(XposedInterface.HookHandle.class, (ignored, operationName, parameters2) -> {
                        hooks.remove(target);
                        return null;
                    });
                });
            });
            hook = CommentAi413Hook.install(framework, CommentAi413HookTest::resolve,
                    new LocalOptions(Map.of(CommentAiSettings.TAKEOVER, true, CommentAiSettings.SEARCH, search != null)),
                    () -> settings, search, null);
        }

        int topMargin() { return ((FrameLayout.LayoutParams) content.getLayoutParams()).topMargin; }

        void createPage() throws Throwable {
            fire(wrapper, "onViewCreated", new Class<?>[]{View.class, Bundle.class}, root, null);
            ShadowLooper.idleMainLooper();
        }

        void attachComposerChild() {
            FrameLayout child = new FrameLayout(activity);
            content.addView(child, new FrameLayout.LayoutParams(-1, -1));
            composer.analysisFragment = new Fragment(activity, child, wrapper);
            assertTrue(child.isShown());
        }

        <T extends View> T control(String tag) {
            T view = root.findViewWithTag(tag);
            assertNotNull(tag, view);
            return view;
        }

        void assertHostPageRestored() throws Exception {
            assertNull(root.findViewWithTag("comment.ai.413.panel"));
            assertSame(root, content.getParent());
            assertTrue(content.isShown());
            assertNull(field(hook, "session"));
        }

        void awaitAnswer(String expected) throws InterruptedException {
            TextView answer = control("comment.ai.413.answer");
            View send = control("comment.ai.413.send");
            long limit = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while ((!expected.contentEquals(answer.getText()) || !send.isEnabled()) && System.nanoTime() < limit) {
                ShadowLooper.getShadowMainLooper().idleFor(Duration.ofMillis(20));
                Thread.sleep(10);
            }
            assertEquals(expected, answer.getText().toString());
        }

        void request() throws Throwable {
            fire(manager, "LIZIZ", new Class<?>[]{Parameter.class}, new Parameter());
            ShadowLooper.idleMainLooper();
        }

        void fire(Object owner, String name, Class<?>[] types, Object... args) throws Throwable {
            Method original = owner.getClass().getMethod(name, types);
            XposedInterface.Hooker callback = hooks.get(original);
            assertNotNull(name, callback);
            callback.intercept(proxy(XposedInterface.Chain.class, (chain, method, callArgs) -> switch (method.getName()) {
                case "getThisObject" -> owner;
                case "getArgs" -> Arrays.asList(args);
                case "getArg" -> args[(Integer) callArgs[0]];
                case "proceed" -> original.invoke(owner, args);
                default -> null;
            }));
        }

        @Override public void close() throws Exception {
            try {
                hook.close();
                follow.close();
                server.close();
            } finally {
                activeFollow.set(null, previousFollow);
                NativeFollowLists.currentAccountUid();
                HostAdaptation.setCurrentProfile(oldProfile);
                activity.finish();
            }
        }
    }
}
