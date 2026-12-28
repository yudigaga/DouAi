package com.douai.module.feature;

import android.app.Activity;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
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
@Config(manifest = Config.NONE, sdk = 35)
public final class AnalyticsDiggHookTest {
    public static final class Work {
        final String aid;
        int type;
        boolean ad;
        Object seriesHighlight;
        Video lvideoBrief;
        Work(String aid) { this.aid = aid; }
        public String getAid() { return aid; }
        public int getAwemeType() { return type; }
        public boolean getIsAdAweme() { return ad; }
    }
    static final class Video { Object highLightInfo = new Object(); }
    enum Operation { DIGG, UNDIGG }
    interface Listener {}
    interface Function {}
    interface Function0 { Object invoke(); }
    static final class Icon {}
    static final class Click implements Function {
        int $t;
        Object l0 = new Icon();
        Click(int type) { $t = type; }
    }
    static final class Model {
        Work b;
        public void XH(Activity owner, Work work, String from, Function0 cancelled, Function0 granted) {}
    }
    static final class Continuation implements Function0 {
        final Object l2, l3, l4;
        final String s1;
        final int $t;
        Continuation(Result listener) {
            l2 = listener.LIZ; l3 = listener.LIZ.b; l4 = listener.LJ;
            s1 = listener.LIZLLL; $t = listener instanceof Undo ? 1 : 0;
        }
        @Override public Object invoke() { return null; }
    }
    static final class Requests {
        public static void LIZ(Work work, Operation action, String source, Listener listener) {}
    }
    static class Result implements Listener {
        Model LIZ;
        String LIZLLL;
        Function LJ;
        Result(Model model, String method, Function callback) { LIZ = model; LIZLLL = method; LJ = callback; }
        public void LIZ(Work work, Operation action) {}
        public void LIZIZ(Work work, Operation action, Exception failure) {}
    }
    static final class Undo extends Result {
        Undo(Model model, Click callback) { super(model, "click_like", callback); }
        @Override public void LIZ(Work work, Operation action) {}
        @Override public void LIZIZ(Work work, Operation action, Exception failure) {}
    }
    static final class Retry {
        Model a;
        String d;
        Function e;
        Work f;
        Exception g;
        Retry(Result failed, Exception error) {
            a = failed.LIZ; d = failed.LIZLLL; e = failed.LJ; f = a.b; g = error;
        }
        public void onSuccess(Object result) {}
    }
    record Pair(String first, int second) {}
    static final class Command {}
    public static final class Sender {
        final Feed mView;
        boolean busy;
        Sender(Feed owner) { mView = owner; }
        public boolean LJII() { return busy; }
        public void onSuccess() {}
        public void onFailed(Exception error) {}
    }
    static final class Feed {
        Work h;
        Sender D = new Sender(this);
        public void onEventDoDiggUpdateCmdEvent(Command command) {}
        public void LJJJ(Work work) {}
        public void LJJJJZ(Work work, String method) {}
        public void LJJJLL(int target, String id, Work work) {}
        public void W3(Exception failure) {}
        public void l2(Pair pair) {}
    }

    private final LocalAnalytics store = LocalAnalytics.get(RuntimeEnvironment.getApplication());
    private final List<BehaviorHookGroup> groups = new ArrayList<>();
    private final Map<String,XposedInterface.Hooker> hooks = new HashMap<>();
    private final Work work = new Work("A");
    private final Model model = new Model();
    private final Feed feed = new Feed();
    private String original;

    @Before public void setup() {
        store.clear();
        store.setEnabled(true);
        model.b = feed.h = work;
        AnalyticsDiggHook.install(framework(), new ClassLoader(getClass().getClassLoader()) {
            @Override public Class<?> loadClass(String name) throws ClassNotFoundException {
                return switch (name) {
                    case "com.ss.android.ugc.aweme.feed.model.Aweme" -> Work.class;
                    case "com.ss.android.ugc.aweme.feed.quick.component.digg.DiggViewModel" -> Model.class;
                    case "com.ss.android.ugc.aweme.feed.quick.component.digg.icondigg.IconDiggPresenter" -> Icon.class;
                    case "com.ss.android.ugc.aweme.feed.quick.presenter.FeedDiggPresenter" -> Feed.class;
                    case "androidx.core.util.Pair" -> Pair.class;
                    case "kotlin.jvm.functions.Function0" -> Function0.class;
                    case "kotlin.jvm.internal.ALambdaS10S2500000_45" -> Continuation.class;
                    case "kotlin.jvm.internal.ALambdaS4715S0100000_45" -> Click.class;
                    case "X.1VPx" -> Requests.class;
                    case "X.1VQ0" -> Operation.class;
                    case "X.1VQ1" -> Listener.class;
                    case "X.1VQJ" -> Result.class;
                    case "X.1VQM" -> Undo.class;
                    case "X.1VQI" -> Retry.class;
                    case "X.0zVh" -> Sender.class;
                    case "X.0YBX" -> Command.class;
                    default -> super.loadClass(name);
                };
            }
        }, store, groups, message -> fail(message));
        original = visit(work);
    }
    @After public void tearDown() {
        for (BehaviorHookGroup group : groups) group.close();
        store.setEnabled(false); store.clear(); store.close();
    }
    private String visit(Work item) {
        return store.beginVisit(store.generation(),item.aid,"short_video","a","作者",List.of(),false,9000,"manual");
    }

    @Test public void nativeIconUsesOriginVisitAndUndoFailureDoesNotChangeState() throws Throwable {
        Result like = new Result(model,"click_like",new Click(54));
        request(like);
        model.b = new Work("B");
        visit(model.b);
        success(like,work); success(like,work);
        assertEquals(List.of(original + ":work_like:manual"), actions());
        model.b = work;
        String next = visit(work);
        Undo failed = new Undo(model,new Click(53));
        request(failed); failure(failed,new Exception()); success(failed,work);
        assertEquals(1,actions().size());
        Undo undo = new Undo(model,new Click(53));
        request(undo); success(undo,work);
        assertEquals(next + ":work_unlike:manual",actions().get(1));
    }

    @Test public void synchronousLoginContinuationCanIssueOnlyItsOwnRequest() throws Throwable {
        Result like = new Result(model,"click_like",new Click(54));
        Result unrelated = new Result(model,"click_like",new Click(54));
        Continuation granted = new Continuation(like);
        nested(model,"XH",()->nested(granted,"invoke",()->{
            send(unrelated, work);
            send(like, work);
        }),null,work,"homepage_hot",null,granted);
        success(unrelated,work);
        assertTrue(actions().isEmpty());
        success(like,work);
        assertEquals(List.of(original + ":work_like:manual"), actions());
    }

    @Test public void asynchronousLoginKeepsOriginalTokenEvenAfterSwitchAndRevisit() throws Throwable {
        Result like = new Result(model,"click_like",new Click(54));
        Continuation granted = new Continuation(like);
        call(model,"XH",null,work,"homepage_hot",null,granted);
        model.b = new Work("B");
        visit(model.b);
        model.b = new Work("A");
        assertNotEquals(original,visit(model.b));
        nested(granted,"invoke",()->send(like, work));
        success(like,work);
        assertEquals(List.of(original + ":work_like:manual"), actions());
        Undo undo = new Undo(model,new Click(53));
        Continuation cancelled = new Continuation(undo);
        call(model,"XH",null,model.b,"homepage_hot",null,cancelled);
        send(undo,model.b);
        success(undo,model.b);
        assertEquals(1,actions().size());
    }

    @Test public void redirectedParentNeverCountsAsTheActiveClip() throws Throwable {
        Work parent = new Work("parent");
        Result like = new Result(model,"click_like",new Click(54));
        Continuation granted = new Continuation(like);
        call(model,"XH",null,work,"homepage_hot",null,granted);
        nested(granted,"invoke",()->send(like,parent));
        success(like,parent);
        likeFeed(work);
        complete(feed.D,"parent",1);
        reject(feed.D);
        work.seriesHighlight = new Object();
        likeFeed(work);
        complete(feed.D,"A",1);
        work.seriesHighlight = null;
        work.lvideoBrief = new Video();
        likeFeed(work);
        complete(feed.D,"A",1);
        assertTrue(actions().isEmpty());
    }

    @Test public void moduleAndUnverifiedOriginsStaySeparateAndAdvertisingNeverCounts() throws Throwable {
        Result auto = new Result(model,"douai_auto",null);
        request(auto); success(auto,work);
        assertEquals(List.of(original + ":work_like:automatic"),actions());
        model.b = new Work("gesture"); String gesture = visit(model.b);
        Result own = new Result(model,"douai_gesture",null);
        request(own); success(own,model.b);
        assertEquals(gesture + ":work_like:manual",actions().get(1));
        model.b = new Work("listen"); String unknown = visit(model.b);
        Result listen = new Result(model,"click_like",null);
        request(listen); success(listen,model.b);
        assertEquals(unknown + ":work_like:unknown",actions().get(2));
        model.b = new Work("ad"); visit(model.b);
        model.b.type=34; request(own); success(own,model.b);
        model.b.type=0; model.b.ad=true; request(own); success(own,model.b);
        assertEquals(3,actions().size());
    }

    @Test public void retriesRequireSameExceptionCallbackWorkAndOriginalVisit() throws Throwable {
        Result initial = new Result(model,"click_like",new Click(54));
        Exception error = new Exception();
        request(initial); failure(initial,error);
        Result repeated = new Result(model,"click_like",initial.LJ);
        nested(new Retry(initial,error),"onSuccess",()->request(repeated),new Object());
        success(repeated,work);
        assertEquals(List.of(original + ":work_like:manual"),actions());
        model.b = new Work("second");
        String second = visit(model.b);
        error = new Exception();
        request(initial); failure(initial,error);
        Retry retry = new Retry(initial,error);
        store.finishVisit(second,0,"window_covered");
        assertNotEquals(second,visit(model.b));
        nested(retry,"onSuccess",()->request(repeated),new Object());
        success(repeated,model.b);
        request(initial); failure(initial,error);
        retry = new Retry(initial,error);
        model.b = new Work("third"); visit(model.b);
        nested(retry,"onSuccess",()->request(repeated),new Object());
        success(repeated,model.b);
        assertEquals(1,actions().size());
    }

    @Test public void feedPairsRequestsWithMatchingStatusAndRejectsUnattributedRetries() throws Throwable {
        nested(feed,"LJJJJZ",()->call(feed,"LJJJLL",1,"A",work),work,"click_double_like");
        complete(feed.D,"A",1);
        complete(feed.D,"A",1);
        assertEquals(List.of(original + ":work_like:manual"),actions());
        nested(feed,"LJJJ",()->call(feed,"LJJJLL",0,"A",work),work);
        reject(feed.D);
        call(feed,"LJJJLL",0,"A",work);
        complete(feed.D,"A",0);
        assertEquals(1,actions().size());
        nested(feed,"LJJJ",()->call(feed,"LJJJLL",0,"A",work),work);
        complete(feed.D,"B",0);
        complete(feed.D,"A",1);
        assertEquals(1,actions().size());
        complete(feed.D,"A",0);
        assertEquals(original + ":work_unlike:manual",actions().get(1));
    }

    @Test public void delayedPairDoesNotConsumeAnotherWorksEntryOnSameSender() throws Throwable {
        likeFeed(work);
        feed.h = new Work("B");
        String second = visit(feed.h);
        likeFeed(feed.h);
        complete(feed.D,"B",1);
        complete(feed.D,"B",1);
        complete(feed.D,"A",1);
        assertEquals(List.of(second + ":work_like:manual",original + ":work_like:manual"),actions());
    }

    @Test public void reusedPairIsIgnoredAcrossUndoAndFailedRelikeButNewEqualPairCanSucceed() throws Throwable {
        Pair old = new Pair("A",1);
        likeFeed(work);
        complete(feed.D,old);
        nested(feed,"LJJJ",()->call(feed,"LJJJLL",0,"A",work),work);
        complete(feed.D,"A",0);
        likeFeed(work);
        complete(feed.D,old);
        reject(feed.D);
        assertEquals(List.of(original + ":work_like:manual", original + ":work_unlike:manual"), actions());
        likeFeed(work);
        complete(feed.D,"A",1);
        assertEquals(original + ":work_like:manual",actions().get(2));
    }

    @Test public void rebindKeepsBothRequestsAndLateFailureCannotCancelNewWork() throws Throwable {
        Sender first = feed.D;
        likeFeed(work);
        Work next = new Work("B");
        String second = visit(next);
        feed.h = next;
        feed.D = new Sender(feed);
        likeFeed(next);
        complete(feed.D,"B",1);
        complete(first,"A",1);
        assertEquals(List.of(second + ":work_like:manual", original + ":work_like:manual"), actions());
        Sender previous = feed.D;
        nested(feed,"LJJJ",()->call(feed,"LJJJLL",0,"B",next),next);
        feed.D = new Sender(feed);
        feed.h = work;
        String last = visit(work);
        nested(feed,"LJJJ",()->call(feed,"LJJJLL",0,"A",work),work);
        reject(previous);
        call(feed,"W3",new Exception());
        complete(feed.D,"A",0);
        assertEquals(last + ":work_unlike:manual", actions().get(2));
    }

    @Test public void commandPerformClickDoesNotBecomeManualAndBusyDispatchIsNotAnotherRequest() throws Throwable {
        nested(feed,"onEventDoDiggUpdateCmdEvent",()->likeFeed(work),new Command());
        feed.D.busy = true;
        likeFeed(work);
        complete(feed.D,"A",1);
        assertEquals(List.of(original + ":work_like:unknown"), actions());
    }

    private void likeFeed(Work item) throws Throwable {
        nested(feed,"LJJJ",()->nested(feed,"LJJJJZ",()->call(feed,"LJJJLL",1,item.aid,item),item,"click_like"),item);
    }
    private void complete(Sender sender,String id,int status) throws Throwable {
        complete(sender,new Pair(id,status));
    }
    private void complete(Sender sender,Pair pair) throws Throwable {
        nested(sender,"onSuccess",()->call(feed,"l2",pair));
    }
    private void reject(Sender sender) throws Throwable {
        Exception bad = new Exception();
        nested(sender,"onFailed",()->call(feed,"W3",bad),bad);
    }

    private List<String> actions() {
        store.snapshot(7);
        File file = new File(RuntimeEnvironment.getApplication().getNoBackupFilesDir(),"douai-analytics/usage.db");
        List<String> result = new ArrayList<>();
        try (SQLiteDatabase db = SQLiteDatabase.openDatabase(file.getPath(),null,SQLiteDatabase.OPEN_READONLY);
             Cursor cursor = db.rawQuery("SELECT token,feature,source FROM actions WHERE stage='success' ORDER BY id",null)) {
            while (cursor.moveToNext()) result.add(cursor.getString(0)+":"+cursor.getString(1)+":"+cursor.getString(2));
        }
        return result;
    }
    private void request(Result result) throws Throwable {
        Continuation granted = new Continuation(result);
        nested(model,"XH",()->nested(granted,"invoke",()->send(result,model.b)),null,model.b,"homepage_hot",null,granted);
    }
    private void send(Result result, Work work) throws Throwable {
        call(Requests.class,"LIZ",work,result instanceof Undo ? Operation.UNDIGG : Operation.DIGG,"homepage_hot",result);
    }
    private void success(Result result, Work item) throws Throwable {
        call(result,"LIZ",item,result instanceof Undo ? Operation.UNDIGG : Operation.DIGG);
    }
    private void failure(Result result, Exception error) throws Throwable {
        call(result,"LIZIZ",model.b,result instanceof Undo ? Operation.UNDIGG : Operation.DIGG,error);
    }
    private interface Next { void run() throws Throwable; }
    private void call(Object receiver,String method,Object... args) throws Throwable {
        nested(receiver,method,()->{},args);
    }
    private void nested(Object receiver,String name,Next next,Object... args) throws Throwable {
        boolean stat = receiver instanceof Class;
        String key = (stat ? (Class<?>) receiver : receiver.getClass()).getSimpleName()+"."+name;
        XposedInterface.Hooker hooker = hooks.get(key);
        assertNotNull(key,hooker);
        hooker.intercept((XposedInterface.Chain) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[]{XposedInterface.Chain.class},(proxy,method,values)->{
                    switch (method.getName()) {
                        case "getThisObject": return stat ? null : receiver;
                        case "getArg": return args[(int)values[0]];
                        case "proceed": next.run(); return null;
                        default: return null;
                    }
                }));
    }
    private XposedInterface framework() {
        ClassLoader loader = getClass().getClassLoader();
        return (XposedInterface) Proxy.newProxyInstance(loader,new Class<?>[]{XposedInterface.class},(proxy,method,values)->{
            if (!method.getName().equals("hook")) return null;
            Method target = (Method)values[0];
            String key = target.getDeclaringClass().getSimpleName()+"."+target.getName();
            return Proxy.newProxyInstance(loader,new Class<?>[]{XposedInterface.HookBuilder.class},(builder,action,args)->{
                if (!action.getName().equals("intercept")) return builder;
                hooks.put(key,(XposedInterface.Hooker)args[0]);
                return Proxy.newProxyInstance(loader,new Class<?>[]{XposedInterface.HookHandle.class},(handle,op,params)->{
                    if (op.getName().equals("unhook")) hooks.remove(key);
                    return null;
                });
            });
        });
    }
}
