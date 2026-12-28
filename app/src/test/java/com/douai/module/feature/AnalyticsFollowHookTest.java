package com.douai.module.feature;

import android.app.Application;
import android.database.sqlite.SQLiteDatabase;
import android.os.Bundle;
import android.view.View;
import com.douai.module.analytics.LocalAnalytics;
import io.github.libxposed.api.XposedInterface;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.io.File;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest=Config.NONE,sdk=35)
public final class AnalyticsFollowHookTest {
    public static class Author {
        String uid = "creator", sec = "secure";
        public String getUid() { return uid; }
        public String getSecUid() { return sec; }
    }
    public static class Work {
        final String aid;
        Author author = new Author();
        boolean ad;
        Work(String id) { aid = id; }
        public String getAid() { return aid; }
        public boolean getIsAdAweme() { return ad; }
    }
    public static class Avatar {
        View C;
        Work h;
        Center m = new Center();
        public void LJJLIIIJ(View view) {}
    }
    public static class Observer {
        Avatar a;
        public void LIZ(Object value) {}
    }
    public static class Center { public void aI(Object value,String key) {} }
    public static class Event {
        int type = 12;
        String from = "feed", enterMethod = "follow_button";
        boolean followFromAvatar = true;
        Work param;
    }
    public static class Panel {
        Sender H = new Sender();
        Work current;
        public Work getCurrentAweme() { return current; }
        public String getEventType() { return "homepage_hot"; }
        public void LLLLIIIILLL(Event event) {}
    }
    public static class Full extends Panel { public void onMaskLayerCancelFollowEvent(Mask mask) {} }
    public static class Mask {
        Work LIZ;
        String LIZIZ = "long_press", LIZJ = "homepage_hot";
    }
    public static class Login {
        Panel a;
        Work b;
        String d="creator",h="secure";
        Event e;
        public void onResultOK() {}
        public void onResultCancelled(Bundle data) {}
    }
    public static class Params {
        String LIZ="creator", LIZIZ="secure", LJI="homepage_hot", LJII="A", LJIIIZ="feed";
        int LIZJ=1;
        Work LJIIIIZZ;
    }
    public static class Sender {
        Panel mView;
        Model mModel = new Model();
        Params g;
        public boolean LJIIJJI(Params p) { return true; }
        public void onSuccess() {}
        public void onFailed(Exception e) {}
    }
    public static class Model {
        Status data;
        public Object getData() { return data; }
    }
    public static class Status {
        int state = 1, status_code;
        String uid = "creator", sec = "secure", aid = "A";
        boolean ok = true;
        public String LJLZ() { return uid; }
        public String LJLLLL() { return sec; }
        public String LJLJLJ() { return aid; }
        public int getFollowStatus() { return state; }
        public boolean LJZL() { return ok; }
    }

    private final Application app = RuntimeEnvironment.getApplication();
    private final LocalAnalytics store = LocalAnalytics.get(app);
    private final List<BehaviorHookGroup> groups = new ArrayList<>();
    private final Map<String,XposedInterface.Hooker> hooks = new HashMap<>();
    private final Full panel = new Full();
    private final Sender sender = panel.H;
    private final Avatar avatar = new Avatar();
    private final Work original = new Work("A");
    private final Event event = new Event();
    private final Params params = new Params();
    private String token;

    @Before public void setup() {
        store.clear(); store.setEnabled(true);
        AnalyticsFollowHook.install(framework(),new ClassLoader(getClass().getClassLoader()) {
            @Override public Class<?> loadClass(String name) throws ClassNotFoundException {
                return switch(name) {
                    case "com.ss.android.ugc.aweme.feed.quick.presenter.FeedAvatarPresenter" -> Avatar.class;
                    case "com.ss.android.ugc.aweme.feed.quick.presenter.FeedAvatarPresenter$observeVM$8" -> Observer.class;
                    case "com.ss.android.ugc.aweme.feed.panel.BaseListFragmentPanel" -> Panel.class;
                    case "com.ss.android.ugc.aweme.feed.panel.FullFeedFragmentPanel" -> Full.class;
                    case "com.ss.android.ugc.aweme.feed.event.VideoEvent" -> Event.class;
                    case "com.ss.android.ugc.aweme.arch.widgets.base.DataCenter" -> Center.class;
                    case "com.ss.android.ugc.aweme.profile.model.FollowStatus" -> Status.class;
                    case "X.0n39" -> Mask.class;
                    case "X.0pcg" -> Sender.class;
                    case "X.0pcl" -> Params.class;
                    case "X.11yN" -> Login.class;
                    default -> super.loadClass(name);
                };
            }
        },store,groups,message -> fail(message));
        avatar.C = new View(app);
        panel.current = avatar.h = event.param = params.LJIIIIZZ = original;
        sender.mView = panel;
        token = visit(original);
    }

    @After public void close() {
        for (var group : groups) group.close();
        store.setEnabled(false); store.clear(); store.close();
    }

    @Test public void acceptedClickAndLateSuccessStayOnOriginalVisitAndDoNotDoubleCount() throws Throwable {
        click();
        send(true);
        assertTrue(actions().isEmpty());
        avatar.h = new Work("B"); visit(avatar.h);
        Status result = new Status();
        result.state = 2;
        success(result); success(result);
        assertEquals(List.of(token+":work_follow:manual"),actions());
    }

    @Test public void automaticButtonMarkerCoversTheOriginalClickAndExpiresBeforeTheNextOne() throws Throwable {
        avatar.C.setOnClickListener(view -> {
            try { click(); } catch (Throwable error) { throw new AssertionError(error); }
        });
        assertTrue(AnalyticsFollowHook.performAutomaticClick(avatar.C));
        send(true); success(new Status());
        assertEquals(List.of(token+":work_follow:automatic"),actions());
        unfollow();
        Event next = new Event(); next.param = original;
        invoke(avatar,"LJJLIIIJ",()->invoke(avatar.m,"aI",null,next,"feed_internal_event"),avatar.C);
        invoke(panel,"LLLLIIIILLL",()->accepted(true),next);
        success(new Status());
        assertEquals(token+":work_follow:manual",actions().get(2));
    }

    @Test public void longPressCanUseTheJustCoveredVisit() throws Throwable {
        store.finishVisit(token,750,"window_covered");
        unfollow();
        assertEquals(List.of(token+":work_unfollow:manual"),actions());
    }

    @Test public void observerAloneDoesNotProveAUserClick() throws Throwable {
        Observer observer = new Observer(); observer.a = avatar;
        event.type = 38; params.LIZJ=0; params.LJIIIZ="head_icon";
        invoke(observer,"LIZ",()->invoke(avatar.m,"aI",null,event,"feed_internal_event"),Boolean.FALSE);
        send(true);
        Status status = new Status(); status.state=0;
        success(status);
        assertEquals(List.of(token+":work_unfollow:unknown"),actions());
    }

    @Test public void asynchronousLoginCannotUseARevisitedCardOrACancelledCommand() throws Throwable {
        click(); invoke(panel,"LLLLIIIILLL",null,event);
        Login login = login();
        visit(new Work("B")); assertNotEquals(token,visit(original));
        invoke(login,"onResultOK",()->accepted(true));
        success(new Status());
        assertEquals(List.of(token+":work_follow:manual"),actions());
        unfollow();
        Event other = new Event(); other.param = original;
        invoke(avatar,"LJJLIIIJ",()->invoke(avatar.m,"aI",null,other,"feed_internal_event"),avatar.C);
        invoke(panel,"LLLLIIIILLL",null,other);
        login.e = other;
        invoke(login,"onResultCancelled",null,new Bundle());
        invoke(login,"onResultOK",()->accepted(true));
        success(new Status());
        assertEquals(2,actions().size());
    }

    @Test public void loginFromACompletesOnBButUsesOriginalCreatorAndVisit() throws Throwable {
        click(); invoke(panel,"LLLLIIIILLL",null,event);
        Login login = login();
        panel.current = avatar.h = new Work("B");
        panel.current.author.uid="creator-B";
        panel.current.author.sec="secure-B";
        String other = visit(panel.current);
        assertNotEquals(token,other);
        params.LJII="B";
        invoke(login,"onResultOK",()->accepted(true));
        success(new Status());
        Status wrongCreator = new Status();
        wrongCreator.aid="B"; wrongCreator.uid="creator-B"; wrongCreator.sec="secure-B";
        success(wrongCreator);
        assertTrue(actions().isEmpty());
        Status confirmed = new Status(); confirmed.aid="B";
        success(confirmed);
        assertEquals(List.of(token+":work_follow:manual"),actions());
        assertEquals(other,store.currentVisitToken("B"));
    }

    @Test public void loginCannotSupplyUnverifiedSourceOrReplaceTheOriginalTarget() throws Throwable {
        for (int i=0;i<5;i++) {
            panel.current = avatar.h = original;
            visit(original);
            Event fresh = new Event(); fresh.param=original;
            invoke(avatar,"LJJLIIIJ",()->invoke(avatar.m,"aI",null,fresh,"feed_internal_event"),avatar.C);
            invoke(panel,"LLLLIIIILLL",null,fresh);
            Login login=login(); login.e=fresh;
            panel.current=avatar.h=new Work("B");
            visit(panel.current);
            params.LJII="B"; params.LJIIIIZZ=original;
            switch (i) {
                case 0 -> params.LJII="unrelated";
                case 1 -> login.d="other";
                case 2 -> login.h="other";
                case 3 -> login.b=new Work("A");
                case 4 -> params.LJIIIIZZ=new Work("A");
            }
            invoke(login,"onResultOK",()->accepted(true));
            Status result=new Status(); result.aid=params.LJII;
            success(result);
            assertTrue("case "+i,actions().isEmpty());
        }
    }

    @Test public void mismatchedStatusRollbackFailuresAndRefusedRequestsDoNotCount() throws Throwable {
        click(); send(false); success(new Status());
        freshRequest(); invoke(sender,"onFailed",null,new Exception()); success(new Status());
        for (int i=0; i<6; i++) {
            freshRequest();
            Status status = new Status();
            switch(i) {
                case 0 -> status.uid="wrong";
                case 1 -> status.sec="wrong";
                case 2 -> status.status_code=2149;
                case 3 -> status.ok=false;
                case 4 -> status.aid="B";
                case 5 -> status.state=4;
            }
            success(status);
        }
        assertTrue(actions().isEmpty());
    }

    @Test public void requestMustBelongToTheExactWorkAndTheTargetAuthor() throws Throwable {
        params.LIZIZ="another-user"; freshRequest(); success(new Status());
        params.LIZIZ="secure"; params.LIZ="another-user"; freshRequest(); success(new Status());
        params.LIZ="creator"; params.LJIIIIZZ=new Work("A"); freshRequest(); success(new Status());
        params.LJIIIIZZ=original; params.LJII="B"; freshRequest(); success(new Status());
        params.LJII="A"; original.ad=true; freshRequest(); success(new Status());
        assertTrue(actions().isEmpty());
    }

    @Test public void aReplayedResultOrAnUnrelatedCreatorCannotConsumeTheNextRequest() throws Throwable {
        Status first = new Status();
        click(); send(true); success(first);
        unfollow();
        freshRequest();
        success(first);
        Status unrelated = new Status(); unrelated.uid="someone-else";
        success(unrelated);
        assertEquals(2,actions().size());
        success(new Status());
        assertEquals(token+":work_follow:manual",actions().get(2));
    }

    @Test public void rejectedSecondDispatchDoesNotInvalidateAnEarlierAcceptedRequest() throws Throwable {
        click(); send(true);
        Event ignored = new Event(); ignored.param=original;
        Params rejected = new Params(); rejected.LJIIIIZZ=original;
        invoke(avatar,"LJJLIIIJ",()->invoke(avatar.m,"aI",null,ignored,"feed_internal_event"),avatar.C);
        invoke(panel,"LLLLIIIILLL",()->invoke(sender,"LJIIJJI",null,rejected),ignored);
        success(new Status());
        assertEquals(List.of(token+":work_follow:manual"),actions());
    }

    private String visit(Work work) {
        return store.beginVisit(store.generation(),work.aid,"short_video",work.author.uid,"作者",List.of(),false,9500,"manual");
    }
    private Login login() {
        Login login = new Login(); login.a=panel; login.b=original; login.e=event;
        return login;
    }
    private void freshRequest() throws Throwable {
        Event fresh = new Event(); fresh.param=original;
        invoke(avatar,"LJJLIIIJ",()->invoke(avatar.m,"aI",null,fresh,"feed_internal_event"),avatar.C);
        invoke(panel,"LLLLIIIILLL",()->accepted(true),fresh);
    }
    private void click() throws Throwable {
        invoke(avatar,"LJJLIIIJ",()->invoke(avatar.m,"aI",null,event,"feed_internal_event"),avatar.C);
    }
    private void send(boolean accepted) throws Throwable {
        invoke(panel,"LLLLIIIILLL",()->accepted(accepted),event);
    }
    private void accepted(boolean ok) throws Throwable {
        invoke(sender,"LJIIJJI",ok ? () -> sender.g=params : null,params);
    }
    private void success(Status status) throws Throwable {
        sender.mModel.data=status;
        invoke(sender,"onSuccess",null);
    }
    private void unfollow() throws Throwable {
        Mask mask = new Mask(); mask.LIZ=original;
        Params cancel = new Params();
        cancel.LJIIIIZZ = original;
        cancel.LIZJ=0; cancel.LJIIIZ="long_press";
        invoke(panel,"onMaskLayerCancelFollowEvent",()->invoke(sender,"LJIIJJI",()->sender.g=cancel,cancel),mask);
        Status status = new Status(); status.state=0;
        success(status);
    }
    private List<String> actions() {
        store.snapshot(7);
        File file = new File(app.getNoBackupFilesDir(),"douai-analytics/usage.db");
        List<String> result = new ArrayList<>();
        try (SQLiteDatabase db = SQLiteDatabase.openDatabase(file.getPath(),null,SQLiteDatabase.OPEN_READONLY);
             var c = db.rawQuery("SELECT token,feature,source FROM actions WHERE stage='success' ORDER BY id",null)) {
            while (c.moveToNext()) result.add(c.getString(0)+":"+c.getString(1)+":"+c.getString(2));
        }
        return result;
    }
    private interface Step { void run() throws Throwable; }
    private void invoke(Object receiver, String name, Step body, Object... args) throws Throwable {
        var target=hooks.get(name); assertNotNull(name,target);
        target.intercept((XposedInterface.Chain) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[]{XposedInterface.Chain.class},(proxy,method,values)->switch(method.getName()) {
                    case "getThisObject" -> receiver;
                    case "getArg" -> args[(int)values[0]];
                    case "proceed" -> { if (body!=null) body.run(); yield body!=null; }
                    default -> null;
                }));
    }
    private XposedInterface framework() {
        ClassLoader loader=getClass().getClassLoader();
        return (XposedInterface) Proxy.newProxyInstance(loader,new Class<?>[]{XposedInterface.class},(proxy,method,values)->{
            if (!method.getName().equals("hook")) return null;
            String name=((Method)values[0]).getName();
            return Proxy.newProxyInstance(loader,new Class<?>[]{XposedInterface.HookBuilder.class},(builder,action,args)->{
                if (!action.getName().equals("intercept")) return builder;
                hooks.put(name,(XposedInterface.Hooker)args[0]);
                return Proxy.newProxyInstance(loader,new Class<?>[]{XposedInterface.HookHandle.class},(handle,op,params)->{
                    if (op.getName().equals("unhook")) hooks.remove(name);
                    return null;
                });
            });
        });
    }
}
