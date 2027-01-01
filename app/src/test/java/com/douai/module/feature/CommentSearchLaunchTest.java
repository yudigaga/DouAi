package com.douai.module.feature;

import android.app.Activity;
import android.app.AlertDialog;
import com.douai.module.scan.HostAdaptation;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.shadows.ShadowToast;
import static org.junit.Assert.*;

/** Exercise the production request API through registered native panel callbacks and an Android dialog. */
@RunWith(RobolectricTestRunner.class) @Config(manifest=Config.NONE,sdk=35) @LooperMode(LooperMode.Mode.PAUSED)
public class CommentSearchLaunchTest {
    public static final class Account {
        public static Account userService(){return new Account();}
        public String getCurUserId(){return "11";}
    }
    public static final class Comment {
        public String cid="1",awemeId="22",text="needle",replyId,replyToReplyId,rootCommentId;
        public List<?> textExtra;
        public DisplayUser user;
        @com.google.gson.annotations.SerializedName("comment_audio") public Speech audio;
    }
    public record DisplayUser(String uid, String name) {
        public String getUid(){return uid;}
        public String getNickname(){return name;}
    }
    public enum TranslationStatus { TRANSLATED_SHOW, TRANSLATED_HIDE }
    public static final class TranslationState {
        public String text,truncatedText;
        public Boolean isFolded=false;
        public TranslationStatus translateStatus=TranslationStatus.TRANSLATED_HIDE;
        public void LJIILL(TranslationStatus status){translateStatus=status;}
        public void LJIILIIL(String value){text=value;}
        public void LJIIIZ(Boolean value){isFolded=value;}
        public void LJIILLIIL(String value){truncatedText=value;}
    }
    public static final class KTranslation {
        public TranslationStatus LJIIL=TranslationStatus.TRANSLATED_HIDE;
        public String LJIILIIL;
        public Boolean LJIILLIIL=false;
    }
    public static final class Speech {
        @com.google.gson.annotations.SerializedName("asr_text") public String text;
        @com.google.gson.annotations.SerializedName("block_asr_show") public boolean blocked;
        Speech(String text,boolean blocked){this.text=text;this.blocked=blocked;}
    }
    public static class Cell {
        final Comment comment=new Comment();
        public final Comment a=comment;
        public final TranslationState m=new TranslationState();
        Cell(){} Cell(int cid,String text){comment.cid=""+cid;comment.text=text;}
        public Comment getComment(){return comment;}
    }
    public static class Adapter {}
    public static final class Rows extends Adapter {
        final List<Object> data=new ArrayList<>();
        boolean footerDisabled;
        public List<?> getData(){return data;}
        public boolean LJZ(){return false;}
        public boolean LJLIL(){return footerDisabled;}
    }
    public static final class Recycler {
        final Rows rows=new Rows();
        public Adapter getAdapter(){return rows;}
        public void scrollToPosition(int position){}
    }
    public static class Fragment {}
    public static final class NativePanel extends Fragment {
        final Activity owner; final Recycler recycler=new Recycler();
        String aid="22";
        NativePanel(Activity owner){this.owner=owner;}
        public Activity getActivity(){return owner;}
        public String getAwemeId(){return aid;}
        public boolean isShowing(){return true;}
        public Recycler LLLILZLLLI(){return recycler;}
        public void onShow(){} public void onResume(){} public void onPause(){}
        public void pk(Event ignored){} public void onDismiss(String reason){} public void onDestroyView(){}
    }
    public static final class Event {}
    public static final class Module {
        public Fragment g;
        public void LJI(Event event){} public void LJJJJZI(List<?> data,boolean mode){}
        public void LJJJJLI(List<?> data,boolean more){}
    }
    public static class FetchAbility {}
    public static final class Registry {
        static Fetch fetch;
        public static Object LIZ(Class<?> ability,Fragment fragment){return fetch;}
    }
    public static final class Page { public boolean hasMore=true; }
    public static final class Request { boolean busy; public boolean LJIIIZ(){return busy;} }
    public static final class State { public Request LIZ=new Request(); }
    public static final class Fetch extends FetchAbility {
        public Fragment b; final State state=new State(); final Page page=new Page(); int loads;
        public String LJIIIZ(){return "22";} public State LJIIJJI(){return state;}
        public String LJIIIIZZ(){return "22";} public State LJIIJ(){return state;}
        public Page getData(){return page;} public void loadMore(){loads++;}
    }
    public static final class KCell extends Cell {
        public boolean u,z;
        public final Comment o=comment;
        public final KTranslation e=new KTranslation();
        KCell(int id){super(id,"row "+id);}
    }
    public static final class KPanel extends Fragment {
        final Activity owner; final KBridge U=new KBridge();
        KPanel(Activity owner){this.owner=owner;}
        public String zM(){return "22";}public boolean isShowing(){return true;}public Activity getActivity(){return owner;}
        public void onShow(){}public void onResume(){}public void pk(Event e){}public void onPause(){}
        public void onDismiss(String why){}public void onDestroyView(){}
    }
    public static class KDelegateBase {}
    public static final class KBridge { public KDelegateBase LIZJ=new KDelegate(); }
    public static final class KDelegate extends KDelegateBase {public KLazy LIZIZ=new KLazy();}
    public static final class KLazy {
        final KPanelVm value=new KPanelVm();public boolean isInitialized(){return true;}public Object getValue(){return value;}
    }
    public static final class KPanelVm{public KVm l=new KVm();}
    public static final class Scroll {public void LIZLLL(int position,int offset){}}
    public static final class KVm{public KManager M=new KManager();public Pages g=new PageProxy();public Scroll YD(){return new Scroll();}}
    public interface Pages {boolean hasMore();void Wl();}
    public static final class PageProxy implements Pages{
        public Pages b=new KList();public boolean hasMore(){return b.hasMore();}public void Wl(){b.Wl();}
    }
    public enum Phase {IDLE,LOAD_MORE}
    public static final class StateValue{public Phase LJ=Phase.IDLE;}
    public static final class Flow{public Object getValue(){return value;}final StateValue value=new StateValue();}
    public static final class KList implements Pages{
        public Flow f=new Flow();boolean hasMore=true;int loads;
        public boolean hasMore(){return hasMore;}public void Wl(){loads++;f.value.LJ=Phase.LOAD_MORE;}
    }
    public static class KManagerBase{}
    public static class ControllerBase{}
    public static final class Controller extends ControllerBase{public void LJIIJJI(List<?> list){}}
    public static final class KManager extends KManagerBase {
        public ControllerBase LIZJ=new Controller(); List<Cell> rows=new ArrayList<>();
        public List<?> LIZLLL(){return rows;}
    }
    public static class HandlerEvent{}
    public static final class RefreshEvent extends HandlerEvent{}
    public static final class Events{public KManagerBase LIZIZ; public void LIZ(HandlerEvent event){}}
    static Class<?> resolveKmp(String name)throws ClassNotFoundException {
        final String k="com.douyin.kmp.comment.comment.commentpanellist.list.";
        Map<String,Class<?>> m=Map.ofEntries(
            Map.entry("com.ss.android.ugc.aweme.comment.commentlist.kmp.KmpCommentListFragment",KPanel.class),
            Map.entry("X.0MbR",KBridge.class),Map.entry("X.0Mbd",KDelegateBase.class), Map.entry("X.0MbU",KDelegate.class),
            Map.entry("kotlin.Lazy",KLazy.class),Map.entry(k+"KCmtListPanelViewModel",KPanelVm.class),Map.entry(k+"KCmtListViewModel",KVm.class),
            Map.entry("X.0Mff",KManager.class),Map.entry("X.0Mey",Controller.class),Map.entry("X.0MAN",ControllerBase.class),
            Map.entry("X.0Mbe",KManagerBase.class),Map.entry("X.0Mh4",Events.class),Map.entry("X.0MhE",RefreshEvent.class),
            Map.entry("X.0Lzw",HandlerEvent.class),Map.entry("X.0MXK",KCell.class),
            Map.entry("androidx.compose.foundation.lazy.LazyListState",Scroll.class),
            Map.entry("X.0MZo",Pages.class),Map.entry("X.0MZn",PageProxy.class),
            Map.entry("kotlinx.coroutines.flow.StateFlow",Flow.class),Map.entry("com.bytedance.kmp.klist.KListViewModel",KList.class));
        Class<?> r=m.getOrDefault(name,TYPES.get(name));if(r==null)throw new ClassNotFoundException(name);return r;
    }
    static final Map<String,Class<?>> TYPES=Map.ofEntries(
        Map.entry("com.ss.android.ugc.aweme.comment.model.Comment",Comment.class),Map.entry("X.13Tl",Cell.class),
        Map.entry("com.ss.android.ugc.aweme.account.AccountProxyService",Account.class),
        Map.entry("com.ss.android.ugc.aweme.comment.ui.CommentListFragment",NativePanel.class),
        Map.entry("androidx.recyclerview.widget.RecyclerView",Recycler.class),
        Map.entry("androidx.recyclerview.widget.RecyclerView$Adapter",Adapter.class),
        Map.entry("com.ss.android.ugc.aweme.comment.adapter.CommentAdapter",Rows.class),
        Map.entry("com.ss.android.ugc.aweme.comment.commentlist.listcontainer.commentlist.refactor.CommentListRecyclerUiModule",Module.class),
        Map.entry("androidx.fragment.app.Fragment",Fragment.class),Map.entry("X.13RB",Event.class),Map.entry("X.11ue",Event.class),
        Map.entry("androidx.lifecycle.LifecycleOwner",Fragment.class),Map.entry("X.11gi",Registry.class),
        Map.entry("com.ss.android.ugc.aweme.arch.ability.ICmtAbility",Object.class),
        Map.entry("com.ss.android.ugc.aweme.comment.ui.viewmodels.IFetchViewModelAbility",FetchAbility.class),
        Map.entry("com.ss.android.ugc.aweme.comment.commentlist.listcontainer.commentlist.CommentListDataFetchHelper",Fetch.class));

    static <T> T mock(Class<T> type,java.lang.reflect.InvocationHandler handler) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(),new Class<?>[]{type},handler));
    }
    final Map<Method,XposedInterface.Hooker> hooks=new HashMap<>();
    final XposedInterface api=mock(XposedInterface.class,(p,m,a)->{
        if(!m.getName().equals("hook"))return null;
        Method target=(Method)a[0];
        return mock(XposedInterface.HookBuilder.class,(b,build,params)->{
            if(!build.getName().equals("intercept"))return b;
            hooks.put(target,(XposedInterface.Hooker)params[0]);
            return mock(XposedInterface.HookHandle.class,(h,op,args)->null);
        });
    });
    void fire(Object receiver,Method method,Object... args)throws Throwable{
        hooks.get(method).intercept(mock(XposedInterface.Chain.class,
            (p,m,a)->m.getName().equals("getThisObject")?receiver:m.getName().equals("getArgs")?Arrays.asList(args):
                    m.getName().equals("getArg")?args[(Integer)a[0]]:null));
    }
    void shown(NativePanel panel)throws Throwable{fire(panel,NativePanel.class.getMethod("onShow"));}
    static Object field(Object owner,String name)throws Exception {
        var f=owner.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(owner);
    }
    static String status(Object view)throws Exception{
        return (String)((androidx.compose.runtime.State<?>)field(view,"status$delegate")).getValue();
    }
    public static final class Recycler413 extends android.view.View {
        final Rows rows = new Rows();
        int position=-1;
        public Recycler413(Activity activity) { super(activity); }
        public Adapter getAdapter() { return rows; }
        public void scrollToPosition(int position) { this.position=position; }
    }

    public static final class Native413 extends Fragment {
        final Activity owner;
        final Recycler413 recycler;
        String aid = "22";

        Native413(Activity owner) {
            this.owner = owner;
            recycler = new Recycler413(owner);
        }

        public Activity getActivity() { return owner; }
        public String getAwemeId() { return aid; }
        public boolean isShowing() { return true; }
        public Recycler413 LLLIIII() { return recycler; }
        public void onShow() { }
        public void onResume() { }
        public void onPause() { }
        public void onDismiss(String reason) { }
        public void onDestroyView() { }
    }

    public static final class Module413 {
        public Fragment g;
        public void LJJJJLL(List<?> data, boolean mode) { }
        public void LJJJJL(List<?> data, boolean mode) { }
    }

    static Class<?> nativeTranslationType(String name) throws ClassNotFoundException {
        return switch(name) {
            case "com.ss.android.ugc.aweme.comment.ui.CommentListFragment" -> Native413.class;
            case "com.ss.android.ugc.aweme.comment.commentlist.listcontainer.commentlist.refactor.CommentListRecyclerUiModule" -> Module413.class;
            case "androidx.recyclerview.widget.RecyclerView" -> Recycler413.class;
            case "X.0fB9" -> Cell.class;
            case "X.0fR3" -> Registry.class;
            case "X.0fMT" -> TranslationState.class;
            case "X.0fN1" -> TranslationStatus.class;
            default -> {
                Class<?> type=TYPES.get(name);
                if(type==null)throw new ClassNotFoundException(name);
                yield type;
            }
        };
    }

    private static Cell countingCell(int id, AtomicInteger reads) {
        return new Cell(id,"comment "+id) {
            @Override public Comment getComment(){reads.incrementAndGet();return super.getComment();}
        };
    }

    @Test public void bookmarkOnlyPanelReadsCurrentRowsOnDemandAndNeverOnPublication() throws Throwable {
        HostAdaptation.Profile previous=HostAdaptation.currentProfile();
        HostAdaptation.setCurrentProfile(HostAdaptation.PROFILE_410);
        Activity activity=Robolectric.buildActivity(Activity.class).setup().visible().get();
        try(LoadedCommentSearchHook hook=LoadedCommentSearchHook.install(api,TYPES::get,null)){
            NativePanel panel=new NativePanel(activity);
            Module module=new Module();module.g=panel;
            AtomicInteger reads=new AtomicInteger();
            for(int i=1;i<=500;i++)panel.recycler.rows.data.add(countingCell(i,reads));
            shown(panel);
            ShadowLooper.idleMainLooper();
            fire(panel,NativePanel.class.getMethod("onResume"));
            fire(module,Module.class.getMethod("LJJJJZI",List.class,boolean.class),panel.recycler.rows.data,false);
            ShadowLooper.idleMainLooper();
            assertEquals(0,reads.get());
            assertEquals(0,((LoadedCommentIndex)field(hook,"index")).size());
            assertFalse(LoadedCommentSearchHook.locateBookmark(activity,"33","22","30"));
            assertEquals(0,reads.get());
            assertTrue(LoadedCommentSearchHook.locateBookmark(activity,"11","22","30"));
            assertTrue(reads.get()>0);
            panel.recycler.rows.data.clear();
            assertFalse(LoadedCommentSearchHook.locateBookmark(activity,"11","22","30"));
            hook.setOptions(true,false);
            shown(panel);
            hook.setOptions(false,false);
            panel.recycler.rows.data.add(countingCell(90,reads));
            assertTrue(LoadedCommentSearchHook.locateBookmark(activity,"11","22","90"));
            fire(panel,NativePanel.class.getMethod("onPause"));
            assertFalse(LoadedCommentSearchHook.locateBookmark(activity,"11","22","90"));
        } finally {activity.finish();HostAdaptation.setCurrentProfile(previous);}
    }

    @Test public void aFirstEmptyPublicationDoesNotHideRowsAppearingBeforeResume() throws Throwable {
        Activity activity=Robolectric.buildActivity(Activity.class).setup().visible().get();
        try(LoadedCommentSearchHook hook=LoadedCommentSearchHook.install(api,TYPES::get,null)){
            hook.setOptions(true,false);
            NativePanel panel=new NativePanel(activity);
            shown(panel);
            ShadowLooper.idleMainLooper();
            panel.recycler.rows.data.add(new Cell(1,"first"));
            fire(panel,NativePanel.class.getMethod("onResume"));
            ShadowLooper.idleMainLooper();
            assertEquals(1,((LoadedCommentIndex)field(hook,"index")).size());
        } finally {activity.finish();}
    }

    @Test public void repeatedEntrySharesAReadButUpdatesAndRefreshKeepTheirSemantics() throws Throwable {
        Activity activity=Robolectric.buildActivity(Activity.class).setup().visible().get();
        try(LoadedCommentSearchHook hook=LoadedCommentSearchHook.install(api,TYPES::get,null)){
            hook.setOptions(true,false);
            LoadedCommentIndex index=(LoadedCommentIndex)field(hook,"index");
            for(int count:new int[]{50,200,500}){
                NativePanel panel=new NativePanel(activity);
                Module module=new Module();module.g=panel;
                AtomicInteger reads=new AtomicInteger();
                for(int i=1;i<=count;i++)panel.recycler.rows.data.add(countingCell(i,reads));
                Cell last=(Cell)panel.recycler.rows.data.get(count-1);
                last.comment.replyId="1";
                shown(panel);
                ShadowLooper.idleMainLooper();
                fire(panel,NativePanel.class.getMethod("onResume"));
                ShadowLooper.idleMainLooper();
                assertEquals(count,reads.get());
                last.comment.text="same length publication";
                Method changed=Module.class.getMethod("LJI",Event.class);
                fire(module,changed,new Event());
                ShadowLooper.idleMainLooper();
                assertEquals(1,index.find("same length").size());
                panel.recycler.rows.data.remove(count-1);
                fire(module,changed,new Event());
                ShadowLooper.idleMainLooper();
                assertEquals(-1,index.find("same length").get(0).position);
                fire(module,Module.class.getMethod("LJJJJZI",List.class,boolean.class),panel.recycler.rows.data,false);
                fire(module,changed,new Event());
                ShadowLooper.idleMainLooper();
                assertTrue(index.find("same length").isEmpty());
            }
        } finally {activity.finish();}
    }

    @Test public void repeatedPanelExitReleasesTheIndexAndPendingCallbacks() throws Throwable {
        Activity screen=Robolectric.buildActivity(Activity.class).setup().get();
        try(LoadedCommentSearchHook hook=LoadedCommentSearchHook.install(api,CommentSearchLaunchTest::nativeTranslationType,null,true)){
            var main=(android.os.Handler)field(hook,"main");
            var index=(LoadedCommentIndex)field(hook,"index");
            for(int i=0;i<20;i++){
                Native413 fragment=new Native413(screen);
                screen.setContentView(fragment.recycler);
                fragment.recycler.rows.data.add(new Cell(i+1,"test"));
                hook.setOptions(true,false);
                fire(fragment,Native413.class.getMethod("onShow"));
                if(i%2==0)ShadowLooper.idleMainLooper();
                if(i%3==0)fire(fragment,Native413.class.getMethod("onPause"));
                hook.setOptions(false,false);
                assertFalse(main.hasCallbacks((Runnable)field(hook,"drain")));
                assertFalse(main.hasCallbacks((Runnable)field(hook,"checkDialog")));
                assertNull(((java.lang.ref.WeakReference<?>)field(hook,"panel")).get());
                assertEquals(0,index.size());
            }
        } finally {screen.finish();}
    }

    @Test public void onlyTheSavedTimeCanRestoreTheDiscussionAfterAnInPlaceRowChange() throws Throwable {
        Activity screen = Robolectric.buildActivity(Activity.class).setup().get();
        Native413 fragment = new Native413(screen);
        screen.setContentView(fragment.recycler);
        try (LoadedCommentSearchHook hook = LoadedCommentSearchHook.install(api, CommentSearchLaunchTest::nativeTranslationType, null, true)) {
            hook.setOptions(true, false);
            record Span(int type, int start, int end) {}
            Cell row = new Cell(12, "00:42");
            row.comment.textExtra = List.of(new Span(18, 0, 5));
            fragment.recycler.rows.data.add(row);
            fire(fragment, Native413.class.getMethod("onShow"));
            ShadowLooper.idleMainLooper();
            var duration = LoadedCommentSearchHook.class.getDeclaredField("sampledDuration");
            duration.setAccessible(true);
            duration.setLong(hook, 90_000L);
            var position = LoadedCommentSearchHook.class.getDeclaredField("segmentPosition");
            position.setAccessible(true);
            position.set(hook, new com.douai.module.ui.miuix.MiuixCommentSearch.Position(
                    "", 0, false, false, 0, -2, 42_000L, 0, null, 0));
            assertTrue(LoadedCommentSearchHook.canReturnToSegments());
            row.comment.text = "00:43";
            assertFalse(LoadedCommentSearchHook.canReturnToSegments());
            assertNull(position.get(hook));
        }
    }

    @Test public void native413UsesDisplayedRowsAndHonorsTheNativeFooterAndRequestState() throws Throwable {
        Activity screen = Robolectric.buildActivity(Activity.class).setup().get();
        Native413 fragment = new Native413(screen);
        screen.setContentView(fragment.recycler);
        assertTrue(fragment.recycler.isAttachedToWindow());
        Map<String, Class<?>> types = new HashMap<>(TYPES);
        types.put("com.ss.android.ugc.aweme.comment.ui.CommentListFragment", Native413.class);
        types.put("com.ss.android.ugc.aweme.comment.commentlist.listcontainer.commentlist.refactor.CommentListRecyclerUiModule", Module413.class);
        types.put("androidx.recyclerview.widget.RecyclerView", Recycler413.class);
        types.put("X.0fB9", Cell.class);
        types.put("X.0fR3", Registry.class);
        Fetch fetch=new Fetch();
        fetch.b=fragment;
        Registry.fetch=fetch;
        try (LoadedCommentSearchHook hook = LoadedCommentSearchHook.install(api, name -> {
            Class<?> type = types.get(name);
            if (type == null) throw new ClassNotFoundException(name);
            return type;
        }, null, true)) {
            Module413 renderer = new Module413();
            renderer.g = fragment;
            hook.setOptions(true, true);
            Cell current = new Cell(12, "this work");
            Cell stale = new Cell(13, "other work");
            stale.comment.awemeId = "23";
            fragment.recycler.rows.data.addAll(List.of(current, stale));
            fire(fragment, Native413.class.getMethod("onShow"));
            fire(renderer, Module413.class.getMethod("LJJJJLL", List.class, boolean.class), List.of(current.comment), true);
            ShadowLooper.idleMainLooper();
            LoadedCommentIndex visible = (LoadedCommentIndex) field(hook, "index");
            assertEquals(List.of("12"), visible.find("").stream().map(entry -> entry.id).toList());
            assertTrue((Boolean) field(hook, "transcripts"));
            assertTrue(LoadedCommentSearchHook.available(current.comment));
            assertFalse(LoadedCommentSearchHook.available(stale.comment));
            LoadedCommentSearchHook.request(screen,"22",()->true,()->{fail("native panel is already showing");return false;});
            Object search=field(hook,"search");
            assertNotNull(search);
            Runnable next=(Runnable)field(search,"loadMore");
            fragment.recycler.rows.footerDisabled=true;
            next.run();
            assertEquals(0,fetch.loads);
            fragment.recycler.rows.footerDisabled=false;
            fetch.state.LIZ.busy=true;
            next.run();
            assertEquals(0,fetch.loads);
            fetch.state.LIZ.busy=false;
            next.run();next.run();
            assertEquals(1,fetch.loads);
            Cell appended=new Cell(14,"next page");
            fragment.recycler.rows.data.add(appended);
            fetch.page.hasMore=false;
            fire(renderer,Module413.class.getMethod("LJJJJL",List.class,boolean.class),List.of(appended.comment),false);
            ShadowLooper.idleMainLooper();
            next.run();
            assertEquals(1,fetch.loads);
            assertEquals(List.of("12","14"),visible.find("").stream().map(entry->entry.id).toList());

            screen.setContentView(new android.view.View(screen));
            assertFalse(LoadedCommentSearchHook.available(current.comment));
            fragment.recycler.rows.data.clear();
            fire(renderer, Module413.class.getMethod("LJJJJL", List.class, boolean.class), List.of(), true);
            ShadowLooper.idleMainLooper();
            fire(fragment, Native413.class.getMethod("onDismiss", String.class), "close");
            assertFalse(LoadedCommentSearchHook.available(current.comment));
            assertEquals(0, visible.size());
        } finally { Registry.fetch=null; }
    }

    @Test public void failureCanRetryThenDelayedRendererOpensTheActualSearchDialogOnce()throws Throwable{
        Activity a=Robolectric.buildActivity(Activity.class).setup().get();
        NativePanel panel=new NativePanel(a);
        try(LoadedCommentSearchHook hook=LoadedCommentSearchHook.install(api,name->{
            Class<?> type=TYPES.get(name);if(type==null)throw new ClassNotFoundException(name);return type;
        },null)){
            AtomicInteger clicks=new AtomicInteger();
            LoadedCommentSearchHook.request(a,"22",()->true,()->{clicks.incrementAndGet();return true;});
            assertEquals(0,clicks.get());
            hook.setOptions(true,false);
            LoadedCommentSearchHook.request(a,"22",()->true,()->{clicks.incrementAndGet();return false;});
            assertEquals(1,clicks.get());assertTrue(ShadowToast.getTextOfLatestToast().contains("没有可用"));
            LoadedCommentSearchHook.request(a,"22",()->true,()->{clicks.incrementAndGet();return true;});
            LoadedCommentSearchHook.request(a,"22",()->true,()->{clicks.incrementAndGet();return true;});
            assertEquals(2,clicks.get());
            shown(panel);
            ShadowLooper.getShadowMainLooper().idleFor(Duration.ofMillis(350));
            assertNull(field(hook,"dialog"));
            panel.recycler.rows.data.add(new Cell());
            ShadowLooper.getShadowMainLooper().idleFor(Duration.ofMillis(350));
            AlertDialog dialog=(AlertDialog)field(hook,"dialog");assertNotNull(dialog);assertTrue(dialog.isShowing());
            LoadedCommentSearchHook.request(a,"22",()->true,()->{clicks.incrementAndGet();return true;});
            assertSame(dialog,field(hook,"dialog"));assertEquals(2,clicks.get());
            dialog.dismiss();
        }finally{a.finish();}
    }
    @Test public void explicitPageAppends20To40OnSameQueryAndDialogAndOldPanelCannotReplaceIt()throws Throwable{
        Activity a=Robolectric.buildActivity(Activity.class).setup().get();
        NativePanel panel=new NativePanel(a);
        Module module=new Module();module.g=panel;
        Fetch fetch=new Fetch();Registry.fetch=fetch;fetch.b=panel;
        try(LoadedCommentSearchHook hook=LoadedCommentSearchHook.install(api,name->{
            Class<?> type=TYPES.get(name);if(type==null)throw new ClassNotFoundException(name);return type;
        },null)){
            hook.setOptions(true,false);
            for(int i=1;i<=20;i++)panel.recycler.rows.data.add(new Cell(i,i==13?"needle":"plain"));
            shown(panel);
            LoadedCommentSearchHook.request(a,"22",()->true,()->{fail("already showing");return false;});
            AlertDialog dialog=(AlertDialog)field(hook,"dialog");
            Object view=field(hook,"search");assertNotNull(view);
            // The companion Compose UI suite drives the actual editor/button. Drive their callbacks
            // here against an installed hook, native helper, adapter and a real persistent dialog.
            @SuppressWarnings("unchecked")
            var draft=(androidx.compose.runtime.MutableState<String>)field(view,"draft$delegate");draft.setValue("needle");
            @SuppressWarnings("unchecked")
            var changed=(java.util.function.Consumer<String>)field(view,"changed");changed.accept("needle");
            assertTrue(status(view),status(view).contains("已查 20 条已加载评论，命中 1 条"));
            Runnable more=(Runnable)field(view,"loadMore");
            more.run();more.run();assertEquals(1,fetch.loads);
            Method append=Module.class.getMethod("LJJJJLI",List.class,boolean.class);
            // An entire page overlaps earlier CIDs. Its native completion is still a completed page.
            for(int i=1;i<=20;i++)panel.recycler.rows.data.add(new Cell(i,"duplicate"));
            fire(module,append,List.copyOf(panel.recycler.rows.data),true);
            ShadowLooper.idleMainLooper();
            assertTrue(status(view).contains("已查 20 条已加载评论，命中 1 条"));
            more.run();more.run();assertEquals(2,fetch.loads);
            panel.recycler.rows.data.add(new Cell(20,"plain")); // overlapping host page
            for(int i=21;i<=40;i++)panel.recycler.rows.data.add(new Cell(i,i==31?"needle again":"more"));
            fetch.page.hasMore=false;
            Thread worker=new Thread(()->{try{fire(module,append,List.of(),false);}catch(Throwable err){throw new AssertionError(err);}});
            worker.start();worker.join();
            ShadowLooper.idleMainLooper();
            assertSame(dialog,field(hook,"dialog"));assertSame(view,field(hook,"search"));
            assertEquals("needle",draft.getValue());
            assertTrue(status(view),status(view).contains("已查 40 条已加载评论，命中 2 条"));
            more.run();assertEquals(2,fetch.loads);
            panel.recycler.rows.data.clear();panel.recycler.rows.data.add(new Cell(77,"needle after refresh"));
            fire(module,Module.class.getMethod("LJJJJZI",List.class,boolean.class),List.of(new Comment()),false);
            ShadowLooper.idleMainLooper();
            assertTrue(status(view),status(view).contains("已查 1 条已加载评论，命中 1 条"));
            NativePanel b=new NativePanel(a);b.aid="33";Cell newWork=new Cell(88,"different");newWork.comment.awemeId="33";
            b.recycler.rows.data.add(newWork);shown(b);ShadowLooper.idleMainLooper();
            LoadedCommentSearchHook.request(a,"33",()->true,()->false);Object nextView=field(hook,"search");
            fire(module,append,List.of(),true);ShadowLooper.idleMainLooper();
            assertNotSame(view,nextView);assertTrue(status(nextView),status(nextView).contains("已查 1 条已加载评论，命中 1 条"));
            more.run();assertEquals(2,fetch.loads);
        }finally{Registry.fetch=null;a.finish();}
    }
    @Test public void kmpLoadMoreUsesOnlyBoundControllerAndHonorsHostBusyAndEndStates()throws Throwable{
        Activity activity=Robolectric.buildActivity(Activity.class).setup().get();KPanel p=new KPanel(activity);
        KVm vm=((KDelegate)p.U.LIZJ).LIZIZ.value.l;KList page=(KList)((PageProxy)vm.g).b;
        try(LoadedCommentSearchHook hook=LoadedCommentSearchHook.install(api,CommentSearchLaunchTest::resolveKmp,null)){
            for(int i=1;i<=20;i++)vm.M.rows.add(new KCell(i));
            hook.setOptions(true,false);fire(p,KPanel.class.getMethod("onShow"));ShadowLooper.idleMainLooper();
            LoadedCommentSearchHook.request(activity,"22",()->true,()->false);
            Object view=field(hook,"search");Runnable more=(Runnable)field(view,"loadMore");
            page.f.value.LJ=Phase.LOAD_MORE;more.run();assertEquals(0,page.loads);
            page.f.value.LJ=Phase.IDLE;more.run();more.run();assertEquals(1,page.loads);
            KCell invisible=new KCell(90);invisible.z=true;vm.M.rows.add(invisible);
            Method rendered=Controller.class.getMethod("LJIIJJI",List.class);
            fire(vm.M.LIZJ,rendered,vm.M.rows); // publication precedes IDLE
            ShadowLooper.idleMainLooper();
            more.run();assertEquals(1,page.loads);
            page.f.value.LJ=Phase.IDLE;
            ShadowLooper.getShadowMainLooper().idleFor(Duration.ofMillis(420));
            assertTrue(status(view).contains("已查 20 条"));
            more.run();more.run();assertEquals(2,page.loads);
            for(int i=21;i<=40;i++)vm.M.rows.add(new KCell(i));
            KCell hidden=new KCell(41);hidden.z=true;vm.M.rows.add(hidden);
            page.f.value.LJ=Phase.IDLE;page.hasMore=false;
            fire(vm.M.LIZJ,rendered,vm.M.rows);
            ShadowLooper.getShadowMainLooper().idleFor(Duration.ofMillis(450));
            assertSame(view,field(hook,"search"));assertTrue(status(view),status(view).contains("已查 40 条"));
            more.run();assertEquals(2,page.loads);
        }finally{activity.finish();}
    }

    public static final class Kmp413Panel extends Fragment {
        public final Kmp413Bridge U = new Kmp413Bridge();
        final Activity activity;
        final android.view.View rootView;
        String work = "22";
        Kmp413Panel(Activity activity) {
            this.activity = activity;
            rootView = new android.view.View(activity);
        }
        public String mK(){return work;}
        public boolean isShowing(){return true;}
        public Activity getActivity(){return activity;}
        public android.view.View getView(){return rootView;}
        public void onShow(){}
        public void onResume(){}
        public void onPause(){}
        public void onDismiss(String reason){}
        public void onDestroyView(){}
        public void ut(Event ignored){}
    }
    public static class Kmp413DelegateType {}
    public static class Kmp413RowsType {}
    public static final class Kmp413Bridge {public Kmp413DelegateType LIZJ = new Kmp413Delegate();}
    public static final class Kmp413Delegate extends Kmp413DelegateType {public final Kmp413Lazy LIZIZ = new Kmp413Lazy();}
    public static final class Kmp413Lazy {
        final Kmp413PanelVm value = new Kmp413PanelVm();
        boolean ready = true;
        public boolean isInitialized(){return ready;}
        public Object getValue(){assertTrue(ready);return value;}
    }
    public static final class Kmp413PanelVm {
        public final Kmp413Vm m = new Kmp413Vm();
        public Kmp413RowsType D = m.k0;
    }
    public static final class Kmp413Rows extends Kmp413RowsType {
        final List<Cell> data = new ArrayList<>();
        public List<?> LIZLLL(){return data;}
        public void LJIIIZ(List<?> ignored){}
        public void LIZ(int position, Cell item){}
        public void LIZIZ(int position, List<?> items){}
        public void LJIIIIZZ(int position){}
        public void LJIIJ(Cell item){}
        public void LJIIJJI(int position, Cell item){}
    }
    public static final class Kmp413Vm {
        public final Kmp413Rows k0 = new Kmp413Rows();
        public final Kmp413Pages g = new Kmp413Proxy();
        final Kmp413Scroll scroll = new Kmp413Scroll();
        public Kmp413Scroll UF(){return scroll;}
    }
    public static final class Kmp413Scroll {
        int position=-1;
        public void LIZJ(int index,int offset){position=index;}
    }
    public interface Kmp413Pages {boolean hasMore();void tn();}
    public static final class Kmp413Proxy implements Kmp413Pages {
        public Kmp413Pages b = new Kmp413List();
        public boolean hasMore(){return b.hasMore();}
        public void tn(){b.tn();}
    }
    public enum Empty413 {HIDE,EMPTY}
    public static final class State413 {
        public Phase LJ=Phase.IDLE;
        public Empty413 LIZLLL=Empty413.HIDE;
    }
    public static final class Flow413 {
        final State413 value = new State413();
        public Object getValue(){return value;}
    }
    public static final class Kmp413List implements Kmp413Pages {
        public final Flow413 f = new Flow413();
        boolean more=true;
        int requests;
        public boolean hasMore(){return more;}
        public void tn(){requests++;f.value.LJ=Phase.LOAD_MORE;}
    }

    static Class<?> resolveKmp413(String name)throws ClassNotFoundException {
        final String k="com.douyin.kmp.comment.comment.commentpanellist.list.";
        Map<String,Class<?>> classes=Map.ofEntries(
                Map.entry("com.ss.android.ugc.aweme.comment.commentlist.kmp.KmpCommentListFragment",Kmp413Panel.class),
                Map.entry(k+"KCmtListPanelViewModel",Kmp413PanelVm.class),Map.entry(k+"KCmtListViewModel",Kmp413Vm.class),
                Map.entry("X.0fe7",Kmp413Bridge.class),Map.entry("X.0fBM",Kmp413DelegateType.class),
                Map.entry("X.0feU",Kmp413Delegate.class),Map.entry("kotlin.Lazy",Kmp413Lazy.class),
                Map.entry("X.0fBV",Kmp413RowsType.class),Map.entry("X.0fbs",Kmp413Rows.class),
                Map.entry("X.0fB9",Cell.class),Map.entry("X.0fGC",Cell.class),Map.entry("X.0fc1",KCell.class),
                Map.entry("androidx.compose.foundation.lazy.LazyListState",Kmp413Scroll.class),Map.entry("X.0fjv",Event.class),
                Map.entry("X.0S1E",Kmp413Pages.class),Map.entry("X.0S1D",Kmp413Proxy.class),
                Map.entry("X.06OV",Phase.class),Map.entry("X.06Oq",Empty413.class),Map.entry("X.06OZ",State413.class),
                Map.entry("kotlinx.coroutines.flow.StateFlow",Flow413.class),Map.entry("kotlinx.coroutines.flow.MutableStateFlow",Flow413.class),
                Map.entry("com.bytedance.kmp.klist.KListViewModel",Kmp413List.class));
        Class<?> resolved=classes.getOrDefault(name,TYPES.get(name));
        if (resolved==null) throw new ClassNotFoundException(name);
        return resolved;
    }

    @Test public void kmp413SearchAndJumpFollowOnlyTheBoundRenderedRows()throws Throwable {
        Activity activity=Robolectric.buildActivity(Activity.class).setup().get();
        Kmp413Panel panel=new Kmp413Panel(activity);
        activity.setContentView(panel.rootView);
        Kmp413Lazy delegate=((Kmp413Delegate)panel.U.LIZJ).LIZIZ;
        Kmp413Vm viewModel=delegate.value.m;
        Kmp413List nativeList=(Kmp413List)((Kmp413Proxy)viewModel.g).b;
        KCell hidden=new KCell(90);hidden.z=true;
        KCell folded=new KCell(91);folded.u=true;
        KCell anotherWork=new KCell(92);anotherWork.comment.awemeId="33";
        KCell current=new KCell(12);
        current.comment.audio=new Speech("转写命中",false);
        viewModel.k0.data.addAll(List.of(hidden,folded,anotherWork,current));
        try(LoadedCommentSearchHook hook=LoadedCommentSearchHook.install(api,CommentSearchLaunchTest::resolveKmp413,null,true)) {
            hook.setOptions(true,true);
            delegate.ready=false;
            fire(panel,Kmp413Panel.class.getMethod("onShow"));
            ShadowLooper.idleMainLooper();
            assertEquals(0,((LoadedCommentIndex)field(hook,"index")).size());
            delegate.ready=true;
            Method published=Kmp413Rows.class.getMethod("LJIIIZ",List.class);
            fire(viewModel.k0,published,viewModel.k0.data);
            ShadowLooper.idleMainLooper();
            LoadedCommentIndex index=(LoadedCommentIndex)field(hook,"index");
            assertEquals(List.of("12"),index.find("").stream().map(entry->entry.id).toList());
            assertEquals(1,index.find("转写命中").size());
            current.comment.audio.blocked=true;
            fire(viewModel.k0,published,viewModel.k0.data);
            ShadowLooper.idleMainLooper();
            assertEquals(0,index.find("转写命中").size());
            assertFalse(LoadedCommentSearchHook.locateBookmark(activity,"11","22","90"));
            assertTrue(LoadedCommentSearchHook.locateBookmark(activity,"11","22","12"));
            assertEquals(3,viewModel.scroll.position);
            LoadedCommentSearchHook.request(activity,"22",()->true,()->{fail("already showing");return false;});
            Object search=field(hook,"search");
            assertNotNull(search);
            Method replace=Kmp413Rows.class.getMethod("LJIIJJI",int.class,Cell.class);
            current.e.LJIIL=TranslationStatus.TRANSLATED_SHOW;
            current.e.LJIILIIL="已展示译文";
            fire(viewModel.k0,replace,3,current);
            ShadowLooper.idleMainLooper();
            assertEquals(1,index.find("已展示译文").size());
            current.e.LJIIL=TranslationStatus.TRANSLATED_HIDE;
            fire(viewModel.k0,replace,3,current);
            ShadowLooper.idleMainLooper();
            assertTrue(index.find("已展示译文").isEmpty());
            Runnable more=(Runnable)field(search,"loadMore");
            nativeList.f.value.LJ=Phase.LOAD_MORE;
            more.run();
            assertEquals(0,nativeList.requests);
            nativeList.f.value.LJ=Phase.IDLE;
            more.run();more.run();
            assertEquals(1,nativeList.requests);
            viewModel.k0.data.add(new KCell(13));
            nativeList.f.value.LJ=Phase.IDLE;
            fire(viewModel.k0,published,viewModel.k0.data);
            ShadowLooper.getShadowMainLooper().idleFor(Duration.ofMillis(450));
            assertSame(search,field(hook,"search"));
            assertEquals(List.of("12","13"),index.find("").stream().map(entry->entry.id).toList());
            nativeList.more=false;
            more.run();
            assertEquals(1,nativeList.requests);
            panel.work="33";
            fire(panel,Kmp413Panel.class.getMethod("ut",Event.class),new Event());
            ShadowLooper.idleMainLooper();
            assertNull(field(hook,"search"));
            assertEquals(List.of("92"),index.find("").stream().map(entry->entry.id).toList());
            more.run();
            assertEquals(1,nativeList.requests);
            activity.setContentView(new android.view.View(activity));
            assertFalse(LoadedCommentSearchHook.available(anotherWork.comment));
            activity.setContentView(panel.rootView);
            viewModel.k0.data.clear();
            nativeList.f.value.LIZLLL=Empty413.EMPTY;
            fire(viewModel.k0,published,viewModel.k0.data);
            ShadowLooper.idleMainLooper();
            LoadedCommentSearchHook.request(activity,"33",()->true,()->{fail("already displaying the empty snapshot");return false;});
            assertTrue(status(field(hook,"search")).contains("已查 0 条"));
            fire(panel,Kmp413Panel.class.getMethod("onDismiss",String.class),"close");
            assertEquals(0,index.size());
        }finally{activity.finish();}
    }
}
