package com.douai.module.feature;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.widget.Toast;
import com.douai.module.ui.miuix.MiuixCommentQuestion;
import com.douai.module.ui.miuix.MiuixCommentSearch;
import com.douai.module.ui.miuix.MiuixDialogBuilder;
import com.douai.module.config.ConfigurationApplyAction;
import com.douai.module.config.LoadedCommentAiSettings;
import com.douai.module.config.HostSettingsStore;
import com.douai.module.diagnostics.DebugLog;
import com.douai.module.diagnostics.DouAiLog;
import com.douai.module.scan.HostAdaptation;
import io.github.libxposed.api.XposedInterface;
import java.lang.ref.WeakReference;
import java.lang.reflect.*;
import java.util.*;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;

/** Reads the rows supplied to the supported panel's renderer. */
public final class LoadedCommentSearchHook implements AutoCloseable {
    private static final String C="com.ss.android.ugc.aweme.comment.";
    private static final String K="com.douyin.kmp.comment.comment.commentpanellist.list.";
    private static volatile LoadedCommentSearchHook active;
    private static volatile String[] workAuthor={"","",""};
    private static final ThreadPoolExecutor summaries = new ThreadPoolExecutor(0, 1, 30,
            TimeUnit.SECONDS, new ArrayBlockingQueue<>(1), action -> {
        Thread thread = new Thread(action, "DouAi-comment-summary");
        thread.setDaemon(true);
        return thread;
    });
    public static void setWorkAuthor(String account,String aid,String authorUid){
        workAuthor=new String[]{account==null?"":account,aid==null?"":aid,authorUid==null?"":authorUid};
    }
    private final List<XposedInterface.HookHandle> handles=new ArrayList<>();
    private final LoadedCommentIndex index=new LoadedCommentIndex();
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ArrayDeque<AlertDialog> configurationDialogs=new ArrayDeque<>();
    private boolean configurationTranscriptRefresh;
    private final RetainedConfigurationAction.Owner configurationActions=new RetainedConfigurationAction.Owner();
    interface Types { Class<?> get(String name) throws ClassNotFoundException; }
    private final Types types;
    private final boolean native413, host417;
    private final Method service, uid, extract;
    private final Field cid, aid, body, parent, root;
    private volatile boolean enabled,transcripts,closed;
    private boolean reading(){return enabled||CommentBookmarks.enabled();}
    private WeakReference<Object> panel=new WeakReference<>(null);
    private Panel current;
    private String account="",work="";
    private boolean pending,reset;
    private enum ReadCause { SHOW, RESUME, LIST, MUTATION, REFRESH, EXPLICIT, BOOKMARK }
    private ReadCause pendingCause;
    private long lastReadFrame=-1;
    private WeakReference<List<?>> sampledList=new WeakReference<>(null);
    private final int[] samples=new int[ReadCause.values().length];
    private int scanned,built,coalesced,frameSamples,maxFrameSamples;
    private long scanNanos;
    private boolean emptyRefresh;
    private final CommentSearchRequest requests=new CommentSearchRequest();
    private Runnable awaiting;
    private AlertDialog dialog;
    private AlertDialog summaryDialog;
    private Future<?> summaryTask;
    private ChatCompletionClient summaryClient;
    private ChatCompletionClient.ReportProgress summaryProgress;
    private String summaryCoverage;
    private LoadedCommentAiSettings previewSettings;
    private Runnable redraw;
    private MiuixCommentSearch search;
    private List<LoadedCommentIndex.Row> displayedMatches = Collections.emptyList();
    private MiuixCommentSearch.Position segmentPosition;
    private long sampledDuration;
    private long loadDeadline;
    private boolean pageTimedOut;
    private long pageRequest,renderedRequest;
    private int sampledAdapterCount=-1;
    private PageState renderedPage;
    private final Runnable drain=() -> { synchronized(this){
        pending=false;
        boolean replace=reset;
        reset=false;
        if(enabled && sample(replace,replace ? ReadCause.REFRESH : pendingCause) && redraw!=null)redraw.run();
    } };
    private final Runnable checkDialog=new Runnable(){public void run(){synchronized(LoadedCommentSearchHook.this){
        if(dialog==null)return;
        try {
            if(!valid()){clear();return;}
            if (previewSettings != null && !previewSettings.current()) invalidatePreview();
            if (summaryProgress != null && summaryDialog.isShowing())
                summaryDialog.setMessage(LoadedCommentSummary.progressText(summaryCoverage, summaryProgress));
            List<?> displayed=current.displayed(panel.get());
            boolean changed=displayed!=null && displayed.size()!=sampledAdapterCount;
            if (native413 && search != null && (sampledDuration <= 0 || search.activeSegmentMillis() != -1)) {
                FeedGestureToolsHook.CommentPlayback playback = playback();
                search.setSeekDuration(playback == null ? 0 : playback.availableDuration());
                if (playback != null && playback.duration() > 0 && playback.duration() != sampledDuration)
                    changed = true;
            }
            // A result callback may precede the renderer's actual publication. Compare size cheaply;
            // unchanged lists are not reflected over on every tick, including during slow page loads.
            if(changed)sample(false,ReadCause.LIST);
            if(loadDeadline!=0){
                PageState state=lastPageState();
                if(state==PageState.END || (current.kmp && renderedRequest==pageRequest && state==PageState.MORE)){
                    loadDeadline=0;pageTimedOut=false;changed=true;
                }else if(SystemClock.elapsedRealtime()>=loadDeadline){loadDeadline=0;pageTimedOut=true;changed=true;}
            }
            if(redraw!=null && (changed || renderedPage!=lastPageState()))redraw.run();
        } catch(Exception | LinkageError unavailable){clear();return;}
        main.postDelayed(this,400);
    }}};

    public static boolean supportsLoadedSearch(HostAdaptation.Profile profile) {
        return profile == HostAdaptation.PROFILE_410 || HostAdaptation.is413Or417(profile);
    }

    public static boolean supportsTranscript(HostAdaptation.Profile profile) {
        return profile == HostAdaptation.PROFILE_410 || HostAdaptation.is413Or417(profile);
    }

    public static LoadedCommentSearchHook install(XposedInterface framework,ClassLoader loader,Consumer<String> log) throws Exception {
        HostAdaptation.Profile profile = HostAdaptation.currentProfile();
        if (!supportsLoadedSearch(profile)) throw new IllegalStateException("No compatible comment renderer profile");
        return install(framework,name->Class.forName(name,false,loader),log, HostAdaptation.is413Or417(profile));
    }
    static LoadedCommentSearchHook install(XposedInterface framework,Types types,Consumer<String> log) throws Exception {
        return install(framework,types,log,false);
    }
    static LoadedCommentSearchHook install(XposedInterface framework,Types types,Consumer<String> log,
                                           boolean native413) throws Exception {
        LoadedCommentSearchHook hook=new LoadedCommentSearchHook(types,native413);
        for(boolean kmp:new boolean[]{false,true}) {
            int start=hook.handles.size();
            try { hook.new Panel(kmp).install(framework); }
            catch(Exception | LinkageError failure) {
                while(hook.handles.size()>start) hook.handles.remove(hook.handles.size()-1).unhook();
                if(log!=null)log.accept("Comment reading "+(kmp?"KMP":"native")+" unavailable: "+failure.getClass().getSimpleName());
            }
        }
        if(hook.handles.isEmpty()) throw new IllegalStateException("No compatible comment panels");
        active=hook; return hook;
    }
    private LoadedCommentSearchHook(Types types, boolean native413) throws Exception {
        this.types=types;
        this.native413=native413;
        this.host417=native413 && HostAdaptation.currentProfile() == HostAdaptation.PROFILE_417;
        Class<?> comment=type(C+"model.Comment");
        extract=method(type(host417 ? "X.0e4y" : native413 ? "X.0fB9" : "X.13Tl"),"getComment",comment);
        cid=field(comment,"cid",String.class); aid=field(comment,"awemeId",String.class);
        parent=field(comment,"replyId",String.class); root=field(comment,"rootCommentId",String.class);
        body=field(comment,"text",String.class);
        service=type("com.ss.android.ugc.aweme.account.AccountProxyService").getDeclaredMethod("userService");
        if(!Modifier.isStatic(service.getModifiers()))throw new NoSuchMethodException("userService");
        uid=service.getReturnType().getMethod("getCurUserId");
        if(uid.getReturnType()!=String.class) throw new NoSuchMethodException("getCurUserId");
    }
    public synchronized void setOptions(boolean searchEnabled,boolean transcriptEnabled) {
        if(enabled && !searchEnabled){cancelRequest();clear(CommentBookmarks.enabled());}
        else if(enabled && transcripts!=transcriptEnabled){
            closeSummary();
            clearResults();
            search=null;loadDeadline=0;pageTimedOut=false;
            index.open(account,work);
            if(dialog!=null){AlertDialog d=dialog;dialog=null;main.post(d::dismiss);}
            redraw=null;main.removeCallbacks(checkDialog);
            schedule(ReadCause.REFRESH);
        }
        enabled=searchEnabled;transcripts=transcriptEnabled;
    }
    public ConfigurationApplyAction prepareOptions(boolean searchEnabled,boolean transcriptEnabled) {
        return new RetainedConfigurationAction(main,()->!closed,configurationActions) {
            private boolean accepted,transcriptChange,drainQueued;
            private AlertDialog previousDialog;
            private int phase;
            @Override void advance(Attempt attempt) { synchronized(LoadedCommentSearchHook.this) {
                if(!accepted) {
                    attempt.check();
                    boolean disable=enabled&&!searchEnabled;
                    transcriptChange=enabled&&searchEnabled&&transcripts!=transcriptEnabled;
                    if((disable||transcriptChange) && dialog!=null && !configurationDialogs.contains(dialog)) configurationDialogs.addLast(dialog);
                    configurationTranscriptRefresh |= transcriptChange;
                    if(disable)once(attempt,()->{cancelRequest();clearState(CommentBookmarks.enabled());});
                    else if(transcriptChange)once(attempt,()->{
                        closeSummary();
                        clearResults();
                        search=null;loadDeadline=0;pageTimedOut=false;
                        index.open(account,work);
                        redraw=null;main.removeCallbacks(checkDialog);
                        main.removeCallbacks(drain);pending=false;reset=false;
                    });
                    enabled=searchEnabled;transcripts=transcriptEnabled;
                    accepted=true;
                }
                if(phase==0) {
                    attempt.check();
                    while(!configurationDialogs.isEmpty()) {
                        attempt.check();
                        previousDialog=configurationDialogs.peekFirst();
                        previousDialog.dismiss();
                        if(dialog==previousDialog)dialog=null;
                        configurationDialogs.removeFirst();previousDialog=null;
                    }
                    phase++;
                }
                if(!searchEnabled)configurationTranscriptRefresh=false;
                if(configurationTranscriptRefresh&&phase==1) {
                    if(!drainQueued) { drainQueued=true;attempt.later(0L);return; }
                    attempt.check();reset=true;drain.run();configurationTranscriptRefresh=false;phase++;
                }
                attempt.success();
            }}
            @Override void release() { previousDialog=null; }
        };
    }
    private Class<?> type(String name)throws Exception{return types.get(name);}
    private static Method method(Class<?> c,String name,Class<?> result,Class<?>...args)throws Exception{
        Method m=c.getDeclaredMethod(name,args);
        if(m.getReturnType()!=result || Modifier.isStatic(m.getModifiers()))throw new NoSuchMethodException(name);
        m.setAccessible(true);return m;
    }
    private static Field field(Class<?> c,String name,Class<?> kind)throws Exception {
        Field f=c.getDeclaredField(name);
        if(f.getType()!=kind || Modifier.isStatic(f.getModifiers()))throw new NoSuchFieldException(name);
        f.setAccessible(true);return f;
    }
    private interface After {void run(Object receiver,List<Object> args)throws Exception;}
    private void after(XposedInterface api,Method m,After callback) {
        XposedInterface.HookHandle h=api.hook(m).setId("DouAi.ReadComments."+m.getDeclaringClass().getName()+"."+m.getName())
                .setExceptionMode(XposedInterface.ExceptionMode.PASSTHROUGH).intercept(chain->{
                    Object result=chain.proceed();
                    if(reading() && Looper.myLooper()==Looper.getMainLooper()) {
                        try {synchronized(this){if(reading())callback.run(chain.getThisObject(),chain.getArgs());}}
                        catch(Exception | LinkageError ignored){}
                    }
                    return result;
                });
        if(h==null)throw new IllegalStateException("Missing comment hook"); handles.add(h);
    }
    private String owner() throws Exception { return (String)uid.invoke(service.invoke(null)); }
    private void clear() { clear(false); }
    private void clear(boolean retainPanel) {
        clearState(retainPanel);
        if(dialog!=null) {AlertDialog d=dialog;dialog=null;main.post(d::dismiss);}
    }
    private void clearState(boolean retainPanel) {
        reportSamples();
        closeSummary();
        clearResults();
        search=null;loadDeadline=0;pageTimedOut=false;sampledAdapterCount=-1;renderedPage=null;
        if(requests.bound(panel.get()))cancelRequest();
        emptyRefresh=false;
        main.removeCallbacks(drain);pending=false;reset=false;index.close();
        redraw=null;main.removeCallbacks(checkDialog);
        if(retainPanel && current!=null && panel.get()!=null)index.open(account,work);
        else {current=null;panel.clear();account="";work="";}
    }
    private void clearResults() {
        displayedMatches = Collections.emptyList();
        segmentPosition = null;
        sampledDuration = 0;
    }
    private long panelFrame() {
        Activity activity=panelActivity();
        android.view.View root=activity==null || activity.getWindow()==null?null:activity.getWindow().peekDecorView();
        return root!=null && root.isAttachedToWindow()?root.getDrawingTime():-1;
    }
    private void schedule(ReadCause cause) {
        if(!enabled)return;
        boolean entry=cause==ReadCause.SHOW || cause==ReadCause.RESUME;
        // A lifecycle echo may share a read. Same-size edits still signal a new publication.
        if(entry && !pending && !reset && lastReadFrame>=0 && lastReadFrame==panelFrame()
                && sampledAdapterCount>0 && samePublication()){
            coalesced++;
            return;
        }
        if(!pending || !entry)pendingCause=cause;
        reset|=cause==ReadCause.REFRESH;
        if(pending){coalesced++;return;}
        pending=true;
        main.post(drain);
    }
    private boolean samePublication(){
        try {
            Object fragment=panel.get();
            List<?> previous=sampledList.get();
            return previous!=null && previous.size()==sampledAdapterCount && fragment!=null
                    && current.displayed(fragment)==previous;
        }catch(Exception | LinkageError unavailable){return false;}
    }
    private void reportSamples(){
        if(DebugLog.isEnabled() && (scanNanos>0 || coalesced>0))
            DouAiLog.event("comment_tools","loaded_comment_sampling","panel_closed",
                    "show="+samples[0]+";resume="+samples[1]+";list="+samples[2]+";mutation="+samples[3]
                    +";refresh="+samples[4]+";explicit="+samples[5]+";bookmark="+samples[6]
                    +";scanned="+scanned+";built="+built+";time_us="+scanNanos/1000
                    +";max_frame_samples="+maxFrameSamples+";coalesced="+coalesced);
        Arrays.fill(samples,0);
        sampledList.clear();
        lastReadFrame=-1;scanNanos=0;scanned=built=coalesced=frameSamples=maxFrameSamples=0;
    }
    private enum PageState { MORE, BUSY, END, UNAVAILABLE }
    private PageState lastPageState(){
        try{return current==null||panel.get()==null?PageState.UNAVAILABLE:current.page(panel.get(),false);}
        catch(Exception|LinkageError unavailable){return PageState.UNAVAILABLE;}
    }
    /** Work arriving on host workers can invalidate presentation. Never retain/merge response payloads;
     * recheck the captured fragment, generation, account and work on the main thread instead. */
    private void afterRender(XposedInterface api,Method m,After callback) {
        afterRender(api,m,null,callback);
    }
    private void afterRender(XposedInterface api,Method m,Function<Object,Boolean> emptyResult,After callback) {
        XposedInterface.HookHandle h=api.hook(m).setId("DouAi.ReadComments."+m.getDeclaringClass().getName()+"."+m.getName())
                .setExceptionMode(XposedInterface.ExceptionMode.PASSTHROUGH).intercept(chain->{
                    if(!enabled)return chain.proceed();
                    long token,request;synchronized(this){token=index.token();request=loadDeadline==0?0:pageRequest;}
                    Object result=chain.proceed();
                    if(enabled){
                        Object receiver=chain.getThisObject();
                        Boolean empty=emptyResult==null?null:emptyResult.apply(chain.getArg(0));
                        Runnable read=()->{synchronized(this){try{
                            if(enabled && token==index.token() && valid())callback.run(receiver,Arrays.asList(empty,request));
                        }catch(Exception|LinkageError ignored){}}};
                        if(Looper.myLooper()==Looper.getMainLooper())read.run();else main.post(read);
                    }
                    return result;
                });
        if(h==null)throw new IllegalStateException("Missing comment render hook");handles.add(h);
    }
    private final class Panel {
        final boolean kmp;
        boolean nativeTranslation;
        final Class<?> fragment;
        final Method id,visible;
        Method recycler,adapter,rows,scroll,vmRows,vmState,lazyReady,lazyValue;
        Field bridge,delegate,slot,vm,manager,controller,eventManager,nativeFragment,folded,hidden;
        Class<?> refreshEvent;
        Class<?> fetchType,fetchAbility;
        Method abilityForFragment,fetchNext,kmpHasMore,kmpNext,kmpValue;
        Class<?> kList,kProxy;
        Field panelRows, kmpPager, kmpDelegate, kmpFlow, kmpPhase, kmpEmptyState;
        Method fragmentView;
        Panel(boolean k)throws Exception {
            kmp=k; fragment=type(C+(k?"commentlist.kmp.KmpCommentListFragment":"ui.CommentListFragment"));
            id=method(fragment,k?(host417 ? "GJ" : native413 ? "mK" : "zM"):"getAwemeId",String.class);
            visible=method(fragment,"isShowing",boolean.class);
        }
        void install(XposedInterface api)throws Exception {
            if (native413) {
                if (kmp) installKmp413(api);
                else installNative413(api);
                return;
            }
            if(kmp){
                Class<?> b=type("X.0MbR"),d=type("X.0MbU"),lazy=type("kotlin.Lazy"),pvm=type(K+"KCmtListPanelViewModel"),
                        lvm=type(K+"KCmtListViewModel"),mgr=type("X.0Mff"),ctrl=type("X.0Mey"),handler=type("X.0Mh4");
                bridge=field(fragment,"U",b);delegate=field(b,"LIZJ",type("X.0Mbd"));slot=field(d,"LIZIZ",lazy);
                lazyReady=method(lazy,"isInitialized",boolean.class);lazyValue=method(lazy,"getValue",Object.class);
                vm=field(pvm,"l",lvm);manager=field(lvm,"M",mgr);controller=field(mgr,"LIZJ",type("X.0MAN"));
                Class<?> cell=type("X.0MXK");folded=field(cell,"u",boolean.class);hidden=field(cell,"z",boolean.class);
                eventManager=field(handler,"LIZIZ",type("X.0Mbe"));refreshEvent=type("X.0MhE");
                vmRows=method(mgr,"LIZLLL",List.class);
                Class<?> state=type("androidx.compose.foundation.lazy.LazyListState");
                vmState=method(lvm,"YD",state);scroll=method(state,"LIZLLL",void.class,int.class,int.class);
                try{
                    Class<?> pages=type("X.0MZo");
                    kList=type("com.bytedance.kmp.klist.KListViewModel");kProxy=type("X.0MZn");
                    kmpHasMore=pages.getMethod("hasMore");
                    kmpValue=type("kotlinx.coroutines.flow.StateFlow").getMethod("getValue");
                    Method next=pages.getMethod("Wl");
                    if(kmpHasMore.getReturnType()==boolean.class && next.getReturnType()==void.class)kmpNext=next;
                }catch(Exception|LinkageError missing){kmpNext=null;}
                afterRender(api,method(ctrl,"LJIIJJI",void.class,List.class),(o,a)->{
                    Object f=panel.get(); if(current!=this || f==null)return;
                    Object mgrNow=manager(f);if(mgrNow!=null && controller.get(mgrNow)==o){
                        if(loadDeadline!=0 && Long.valueOf(pageRequest).equals(a.get(1))){
                            renderedRequest=pageRequest;
                            PageState completedPage=page(f,false);
                            if(completedPage==PageState.MORE || completedPage==PageState.END){loadDeadline=0;pageTimedOut=false;}
                        }
                        schedule(ReadCause.LIST);
                    }
                });
                afterRender(api,method(handler,"LIZ",void.class,type("X.0Lzw")),event->{
                    if(!refreshEvent.isInstance(event))return null;
                    Object page=HostTargets.read(event,"LIZIZ"), items=HostTargets.read(page,"items");
                    return Long.valueOf(0L).equals(HostTargets.read(page,"total"))
                            && (items==null || items instanceof List<?> && ((List<?>)items).isEmpty());
                },(o,a)->{
                    Object f=panel.get();if(current==this && f!=null && a.get(0)!=null && eventManager.get(o)==manager(f)){
                        // The old list may remain visible until its replacement is delivered.
                        index.refresh(index.token());reset=true;
                        loadDeadline=0;pageTimedOut=false;emptyRefresh=Boolean.TRUE.equals(a.get(0));
                    }
                });
            } else {
                Class<?> rv=type("androidx.recyclerview.widget.RecyclerView"),ad=type(C+"adapter.CommentAdapter");
                recycler=method(fragment,"LLLILZLLLI",rv);adapter=method(rv,"getAdapter",type("androidx.recyclerview.widget.RecyclerView$Adapter"));
                rows=method(ad,"getData",List.class);scroll=method(rv,"scrollToPosition",void.class,int.class);
                Class<?> m=type(C+"commentlist.listcontainer.commentlist.refactor.CommentListRecyclerUiModule");
                nativeFragment=field(m,"g",type("androidx.fragment.app.Fragment"));
                afterRender(api,method(m,"LJI",void.class,type("X.13RB")),(o,a)->{
                    if(current==this && nativeFragment.get(o)==panel.get())schedule(ReadCause.MUTATION);
                });
                afterRender(api,method(m,"LJJJJZI",void.class,List.class,boolean.class),
                        rows->rows instanceof List<?> && ((List<?>)rows).isEmpty(),(o,a)->{
                    if(current==this && nativeFragment.get(o)==panel.get()){
                        emptyRefresh=Boolean.TRUE.equals(a.get(0));
                        loadDeadline=0;pageTimedOut=false;
                        schedule(ReadCause.REFRESH);
                    }
                });
                afterRender(api,method(m,"LJJJJLI",void.class,List.class,boolean.class),(o,a)->{
                    if(current==this && nativeFragment.get(o)==panel.get()){
                        // This is the host's onLoadMoreResult, including all-overlap/empty pages.
                        if(loadDeadline!=0 && Long.valueOf(pageRequest).equals(a.get(1))){loadDeadline=0;pageTimedOut=false;}
                        schedule(ReadCause.LIST);
                    }
                });
                installNativePaging("X.11gi");
            }
            after(api,method(fragment,"onShow",void.class),(f,a)->enter(f,ReadCause.SHOW));
            after(api,method(fragment,"onResume",void.class),(f,a)->{if(Boolean.TRUE.equals(visible.invoke(f))) enter(f,ReadCause.RESUME);});
            after(api,method(fragment,"pk",void.class,type("X.11ue")),(f,a)->{
                if(panel.get()==f && !work.equals(id.invoke(f))){clear();if(Boolean.TRUE.equals(visible.invoke(f))) enter(f,ReadCause.SHOW);}
            });
            After end=(f,a)->{if(panel.get()==f)clear();};
            after(api,method(fragment,"onDismiss",void.class,String.class),end);
            after(api,method(fragment,"onDestroyView",void.class),end);
            after(api,method(fragment,"onPause",void.class),end);
        }

        private void installKmp413(XposedInterface api) throws Exception {
            Class<?> bridgeType=type(host417 ? "X.0MD0" : "X.0fe7"), delegateType=type(host417 ? "X.0MD4" : "X.0feU"), lazy=type("kotlin.Lazy");
            Class<?> panelVm=type(K+"KCmtListPanelViewModel"), listVm=type(K+"KCmtListViewModel");
            Class<?> listManager=type(host417 ? "X.0e8l" : "X.0fbs"), row=type(host417 ? "X.0MEI" : "X.0fc1");
            if (!extract.getDeclaringClass().isAssignableFrom(row)) throw new NoSuchMethodException("KMP comment row");
            bridge=field(fragment,host417 ? "X" : "U",bridgeType);
            delegate=field(bridgeType,"LIZJ",type(host417 ? "X.0MDC" : "X.0fBM"));
            slot=field(delegateType,"LIZIZ",lazy);
            lazyReady=method(lazy,"isInitialized",boolean.class);
            lazyValue=method(lazy,"getValue",Object.class);
            vm=field(panelVm,"m",listVm);
            panelRows=field(panelVm,"D",type(host417 ? "X.0MCk" : "X.0fBV"));
            manager=field(listVm,host417 ? "H0" : "k0",listManager);
            vmRows=method(listManager,"LIZLLL",List.class);
            hidden=field(row,"z",boolean.class);
            folded=field(row,"u",boolean.class);
            Class<?> listState=type("androidx.compose.foundation.lazy.LazyListState");
            vmState=method(listVm,host417 ? "pI" : "UF",listState);
            scroll=method(listState,"LIZJ",void.class,int.class,int.class);
            fragmentView=fragment.getMethod("getView");
            if (fragmentView.getReturnType()!=android.view.View.class
                    || Modifier.isStatic(fragmentView.getModifiers())) throw new NoSuchMethodException("KMP fragment view");
            installKmp413Paging(listVm);

            afterRender(api,method(listManager,"LJIIIZ",void.class,List.class),(writer,args)->{
                if (current==this && manager(panel.get())==writer) schedule(ReadCause.LIST);
            });
            Class<?> item=type(host417 ? "X.0cEm" : "X.0fGC");
            for (Method mutation : new Method[]{method(listManager,"LIZ",void.class,int.class,item),
                    method(listManager,"LIZIZ",void.class,int.class,List.class),
                    method(listManager,"LJIIIIZZ",void.class,int.class),
                    method(listManager,"LJIIJ",void.class,item),
                    method(listManager,"LJIIJJI",void.class,int.class,item)}) {
                afterRender(api,mutation,(writer,args)->{
                    if (current==this && manager(panel.get())==writer) schedule(ReadCause.MUTATION);
                });
            }
            after(api,method(fragment,"onShow",void.class),(f,args)->enter(f,ReadCause.SHOW));
            after(api,method(fragment,"onResume",void.class),(f,args)->{
                if (Boolean.TRUE.equals(visible.invoke(f))) enter(f,ReadCause.RESUME);
            });
            after(api,method(fragment,host417 ? "oy" : "ut",void.class,type(host417 ? "X.0cdZ" : "X.0fjv")),(f,args)->{
                if (panel.get()==f && !work.equals(id.invoke(f))) {
                    clear();
                    if (Boolean.TRUE.equals(visible.invoke(f))) enter(f,ReadCause.SHOW);
                }
            });
            After end=(f,args)->{ if (panel.get()==f) clear(); };
            after(api,method(fragment,"onDismiss",void.class,String.class),end);
            after(api,method(fragment,"onDestroyView",void.class),end);
            after(api,method(fragment,"onPause",void.class),end);
        }

        private void installKmp413Paging(Class<?> listVm) {
            try {
                Class<?> pager=type(host417 ? "X.0M2D" : "X.0S1E"), state=type(host417 ? "X.083f" : "X.06OZ");
                kList=type("com.bytedance.kmp.klist.KListViewModel");
                kProxy=type(host417 ? "X.0M2E" : "X.0S1D");
                kmpPager=field(listVm,"g",pager);
                kmpDelegate=field(kProxy,"b",pager);
                kmpFlow=field(kList,"f",type("kotlinx.coroutines.flow.MutableStateFlow"));
                kmpPhase=field(state,host417 ? "C" : "LJ",type(host417 ? "X.083X" : "X.06OV"));
                kmpEmptyState=field(state,host417 ? "B" : "LIZLLL",type(host417 ? "X.083i" : "X.06Oq"));
                kmpValue=method(type("kotlinx.coroutines.flow.StateFlow"),"getValue",Object.class);
                kmpHasMore=method(pager,"hasMore",boolean.class);
                kmpNext=method(pager,host417 ? "kp" : "tn",void.class);
            } catch (Exception | LinkageError unavailable) { kmpNext=null; }
        }

        private void installNative413(XposedInterface api) throws Exception {
            Class<?> recyclerType = type("androidx.recyclerview.widget.RecyclerView");
            Class<?> adapterType = type(C + "adapter.CommentAdapter");
            recycler = method(fragment, host417 ? "LLLFZ" : "LLLIIII", recyclerType);
            adapter = method(recyclerType, "getAdapter", type("androidx.recyclerview.widget.RecyclerView$Adapter"));
            rows = method(adapterType, "getData", List.class);
            scroll = method(recyclerType, "scrollToPosition", void.class, int.class);
            Class<?> renderer = type(C + "commentlist.listcontainer.commentlist.refactor.CommentListRecyclerUiModule");
            nativeFragment = field(renderer, "g", type("androidx.fragment.app.Fragment"));
            installNativePaging(host417 ? "X.0cOD" : "X.0fR3");
            afterRender(api, method(renderer, host417 ? "LJJL" : "LJJJJLL", void.class, List.class, boolean.class),
                    incoming -> incoming instanceof List<?> && ((List<?>) incoming).isEmpty(), (owner, args) -> {
                        if (current == this && nativeFragment.get(owner) == panel.get()) {
                            emptyRefresh = Boolean.TRUE.equals(args.get(0));
                            loadDeadline=0;pageTimedOut=false;
                            schedule(ReadCause.REFRESH);
                        }
                    });
            afterRender(api, method(renderer, host417 ? "LJJJLIIL" : "LJJJJL", void.class, List.class, boolean.class), (owner, args) -> {
                if (current == this && nativeFragment.get(owner) == panel.get()) {
                    if (loadDeadline!=0 && Long.valueOf(pageRequest).equals(args.get(1))) {
                        loadDeadline=0;pageTimedOut=false;
                    }
                    schedule(ReadCause.LIST);
                }
            });
            after(api, method(fragment, "onShow", void.class), (f, args) -> enter(f,ReadCause.SHOW));
            after(api, method(fragment, "onResume", void.class), (f, args) -> {
                if (Boolean.TRUE.equals(visible.invoke(f))) enter(f,ReadCause.RESUME);
            });
            After end = (f, args) -> { if (panel.get() == f) clear(); };
            after(api, method(fragment, "onDismiss", void.class, String.class), end);
            after(api, method(fragment, "onDestroyView", void.class), end);
            after(api, method(fragment, "onPause", void.class), end);
            int before = handles.size();
            try {
                for (Method update : DisplayedCommentTranslation.nativeMutations(types, host417)) {
                    afterRender(api, update, (state, args) -> {
                        if (current == this && dialog != null && enabled) schedule(ReadCause.MUTATION);
                    });
                }
                nativeTranslation = true;
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                while (handles.size() > before) handles.remove(handles.size() - 1).unhook();
                com.douai.module.diagnostics.DouAiLog.failure("comment_tools", "translation_observer", unavailable);
            }
        }

        private void installNativePaging(String registry) {
            try {
                fetchType=type(C+"commentlist.listcontainer.commentlist.CommentListDataFetchHelper");
                fetchAbility=type(C+"ui.viewmodels.IFetchViewModelAbility");
                Method lookup=type(registry).getDeclaredMethod("LIZ",Class.class,type("androidx.lifecycle.LifecycleOwner"));
                if (!Modifier.isStatic(lookup.getModifiers())
                        || lookup.getReturnType()!=type("com.ss.android.ugc.aweme.arch.ability.ICmtAbility")) {
                    throw new NoSuchMethodException("comment ability registry");
                }
                fetchNext=method(fetchType,"loadMore",void.class);
                abilityForFragment=lookup;
            } catch (Exception | LinkageError unavailable) { abilityForFragment=null; }
        }

        void enter(Object f,ReadCause reason)throws Exception {
            String a=owner(), w=(String)id.invoke(f);
            if(!LoadedCommentIndex.id(a)||!LoadedCommentIndex.id(w)){clear();return;}
            if(panel.get()!=f || !account.equals(a)||!work.equals(w)) {
                clear();panel=new WeakReference<>(f);current=this;account=a;work=w;index.open(a,w);
            }
            if(awaiting!=null) requests.bind(a,w,HostTargets.invoke(f,"getActivity"),f);
            schedule(reason);
        }
        Object listVm(Object f)throws Exception {
            Object b=bridge.get(f); if(b==null)return null;
            Object d=delegate.get(b); if(!slot.getDeclaringClass().isInstance(d))return null;
            Object l=slot.get(d); if(l==null || !Boolean.TRUE.equals(lazyReady.invoke(l)))return null;
            Object p=lazyValue.invoke(l);
            if (!vm.getDeclaringClass().isInstance(p)) return null;
            Object value=vm.get(p);
            if (native413 && (value==null || panelRows.get(p)!=manager.get(value))) return null;
            return value;
        }
        Object manager(Object f)throws Exception {Object value=listVm(f);return value==null?null:manager.get(value);}
        Object kmp413State(Object entry)throws Exception {
            Object list=kProxy.isInstance(entry)?kmpDelegate.get(entry):entry;
            Object flow=kList.isInstance(list)?kmpFlow.get(list):null;
            return kmpValue.getDeclaringClass().isInstance(flow)?kmpValue.invoke(flow):null;
        }
        Object kmp413Pager(Object f)throws Exception {
            Object value=listVm(f);
            return value==null || kmpNext==null?null:kmpPager.get(value);
        }
        boolean hasEmptySnapshot(Object f)throws Exception {
            if (!native413 || !kmp) return false;
            Object entry=kmp413Pager(f);
            Object state=entry==null?null:kmp413State(entry);
            return state!=null && enumNamed(kmpPhase.get(state),"IDLE")
                    && enumNamed(kmpEmptyState.get(state),"EMPTY");
        }
        PageState page(Object f,boolean invoke)throws Exception{
            if(kmp){
                if(kmpNext==null)return PageState.UNAVAILABLE;
                if (native413) {
                    Object entry=kmp413Pager(f);
                    if (!kmpNext.getDeclaringClass().isInstance(entry)) return PageState.UNAVAILABLE;
                    Object state=kmp413State(entry);
                    if (state==null) return PageState.UNAVAILABLE;
                    if (!enumNamed(kmpPhase.get(state),"IDLE")) return PageState.BUSY;
                    if (!Boolean.TRUE.equals(kmpHasMore.invoke(entry))) return PageState.END;
                    if (invoke) {
                        kmpNext.invoke(entry);
                        Object updated=kmp413State(entry);
                        if (updated!=null && enumNamed(kmpPhase.get(updated),"LOAD_MORE")) renderedRequest=pageRequest;
                    }
                    return PageState.MORE;
                }
                Object entry=HostTargets.read(listVm(f),"g");
                Object list=kProxy.isInstance(entry)?HostTargets.read(entry,"b"):entry;
                if(!kList.isInstance(list) || !kmpNext.getDeclaringClass().isInstance(entry))return PageState.UNAVAILABLE;
                Object flow=HostTargets.read(list,"f");
                if(!kmpValue.getDeclaringClass().isInstance(flow))return PageState.UNAVAILABLE;
                Object phase=HostTargets.read(kmpValue.invoke(flow),"LJ");
                if(!(phase instanceof Enum<?>))return PageState.UNAVAILABLE;
                if(!"IDLE".equals(((Enum<?>)phase).name()))return PageState.BUSY;
                if(!Boolean.TRUE.equals(kmpHasMore.invoke(entry)))return PageState.END;
                if(invoke)kmpNext.invoke(entry);
                return PageState.MORE;
            }
            if(abilityForFragment==null)return PageState.UNAVAILABLE;
            Object helper=abilityForFragment.invoke(null,fetchAbility,f);
            if(!fetchType.isInstance(helper)||HostTargets.read(helper,"b")!=f
                    || !work.equals(HostTargets.invoke(helper,native413?"LJIIIIZZ":"LJIIIZ")))
                return PageState.UNAVAILABLE;
            Object rv=recycler.invoke(f);Object ad=rv==null?null:adapter.invoke(rv);
            if(!rows.getDeclaringClass().isInstance(ad)
                    || !Boolean.FALSE.equals(HostTargets.invoke(ad,native413?"LJLIL":"LJZ")))return PageState.UNAVAILABLE;
            Object request=HostTargets.read(HostTargets.invoke(helper,native413?"LJIIJ":"LJIIJJI"),"LIZ");
            Object busy=HostTargets.invoke(request,"LJIIIZ");
            Object more=HostTargets.read(HostTargets.invoke(helper,"getData"),"hasMore");
            if(!(busy instanceof Boolean)||!(more instanceof Boolean))return PageState.UNAVAILABLE;
            if((Boolean)busy)return PageState.BUSY;
            if(!(Boolean)more)return PageState.END;
            if(invoke)fetchNext.invoke(helper);
            return PageState.MORE;
        }
        List<?> displayed(Object f)throws Exception{
            if(kmp){Object m=manager(f);return m==null?null:(List<?>)vmRows.invoke(m);}
            Object rv=recycler.invoke(f);
            if (native413 && !visibleNativeRows(rv)) return null;
            Object ad=rv==null?null:adapter.invoke(rv);
            return rows.getDeclaringClass().isInstance(ad)?(List<?>)rows.invoke(ad):null;
        }
        boolean jump(Object f,int pos)throws Exception {
            Object target;
            if(kmp){Object value=listVm(f); target=value==null?null:vmState.invoke(value);}
            else target=recycler.invoke(f);
            if(target==null || native413 && !hasDisplayedView(f))return false;
            if(kmp)scroll.invoke(target,pos,0);else scroll.invoke(target,pos);
            return true;
        }
        boolean hasDisplayedView(Object f)throws Exception {
            return visibleNativeRows(kmp?fragmentView.invoke(f):recycler.invoke(f));
        }
    }
    private static boolean enumNamed(Object value,String name) {
        return value instanceof Enum<?> && name.equals(((Enum<?>)value).name());
    }
    private static boolean visibleNativeRows(Object recycler) {
        return recycler instanceof android.view.View
                && ((android.view.View) recycler).isAttachedToWindow() && ((android.view.View) recycler).isShown();
    }

    private boolean valid() throws Exception {
        Object f=panel.get();return reading() && f!=null && current!=null && work.equals(current.id.invoke(f))
                && account.equals(owner()) && Boolean.TRUE.equals(current.visible.invoke(f))
                && (!native413 || current.hasDisplayedView(f));
    }
    private Activity panelActivity() {
        Object screen = HostTargets.invoke(panel.get(), "getActivity");
        return screen instanceof Activity a ? a : null;
    }
    private FeedGestureToolsHook.CommentPlayback playback() {
        return enabled && native413 ? FeedGestureToolsHook.commentPlayback(panelActivity(), account, work) : null;
    }
    private boolean sample(boolean replace) { return sample(replace,ReadCause.EXPLICIT); }
    private boolean sample(boolean replace,ReadCause cause) {
        long started=DebugLog.isEnabled()?System.nanoTime():0;
        try {
            if(!valid()) {
                if(current!=null && panel.get()!=null && (!account.equals(owner()) || !work.equals(current.id.invoke(panel.get()))))clear();
                return false;
            }
            List<?> list=current.displayed(panel.get());if(list==null)return false;
            long frame=panelFrame();
            if(started!=0){
                samples[cause.ordinal()]++;
                frameSamples=frame<0||lastReadFrame!=frame?1:frameSamples+1;
                maxFrameSamples=Math.max(maxFrameSamples,frameSamples);
            }
            FeedGestureToolsHook.CommentPlayback video = playback();
            long duration = video == null ? sampledDuration : video.duration();
            sampledAdapterCount=list.size();
            List<LoadedCommentIndex.Row> result=new ArrayList<>();
            boolean partial=list.size()>LoadedCommentIndex.SCAN_LIMIT;
            for(int i=0,n=Math.min(list.size(),LoadedCommentIndex.SCAN_LIMIT);i<n;i++){
                if(started!=0)scanned++;
            Object item=list.get(i);if(!extract.getDeclaringClass().isInstance(item))continue;
                if(current.kmp && native413 && !current.hidden.getDeclaringClass().isInstance(item))continue;
                if(current.kmp && current.hidden.getDeclaringClass().isInstance(item)
                        && (current.hidden.getBoolean(item) || current.folded.getBoolean(item)))continue;
                Object c=extract.invoke(item); if(c==null || !work.equals(aid.get(c)))continue;
                String ident=(String)cid.get(c);if(!LoadedCommentIndex.id(ident))continue;
                String replyId=(String)parent.get(c);
                // These hosts use replyId for the floor and replyToReplyId for the direct reply.
                String parentId=native413?replyId:(String)root.get(c);
                if(!LoadedCommentIndex.id(parentId))parentId=replyId;
                if(!LoadedCommentIndex.id(parentId)||ident.equals(parentId))parentId="";
                String direct=native413?LoadedCommentThread.direct(ident,replyId,
                        string(HostTargets.read(c,"replyToReplyId"))):parentId;
                String txt=(String)body.get(c), speech=transcripts?CommentTranscript.read(c):null;
                String translation=enabled && native413 && (current.kmp || current.nativeTranslation)
                        ? DisplayedCommentTranslation.read(item,c,current.kmp,host417) : "";
                partial|=(txt!=null && txt.length()>LoadedCommentIndex.TEXT_LIMIT)||(speech!=null && speech.length()>LoadedCommentIndex.TEXT_LIMIT)
                        || translation.length()>LoadedCommentIndex.TEXT_LIMIT;
                Object user=HostTargets.read(c,"user");
                String authorUid=string(HostTargets.invoke(user,"getUid"));
                String nickname=native413?PlaybackBookmarkStore.clip(string(HostTargets.invoke(user,"getNickname")),64):"";
                String[] author=workAuthor;
                String verifiedAuthor=account.equals(author[0])&&work.equals(author[1])?author[2]:"";
                Object model=HostTargets.read(c,"awemeOfFavoriteComment");
                if(work.equals(HostTargets.invoke(model,"getAid")))verifiedAuthor=string(HostTargets.invoke(model,"getAuthorUid"));
                Boolean published=LoadedCommentIndex.id(verifiedAuthor)&&LoadedCommentIndex.id(authorUid)?verifiedAuthor.equals(authorUid):null;
                Object digged=HostTargets.read(c,"isAuthorDigged");
                int media=(presentList(HostTargets.read(c,"imageList"))?1:0)|(CommentToolsHook.mapped(c,"comment_audio")!=null?2:0)|(presentList(HostTargets.read(c,"videoList"))?4:0);
                result.add(new LoadedCommentIndex.Row(ident,parentId,txt,speech,i,media,authorUid,published,
                        digged instanceof Boolean?(Boolean)digged:null,number(HostTargets.read(c,"diggCount")),LoadedCommentIndex.timestamp(HostTargets.read(c,"createTime")),
                        CommentSegments.times(c, txt, duration),direct,nickname,translation));
                if(result.size()>LoadedCommentIndex.LIMIT){partial=true;break;}
            }
            if(replace)index.refresh(index.token());
            index.update(index.token(),result,partial);
            sampledDuration = duration;
            if(started!=0)built+=result.size();
            if(!result.isEmpty())emptyRefresh=false;
            if(sampledList.get()!=list)sampledList=new WeakReference<>(list);
            lastReadFrame=frame;
            return true;
        }catch(Exception | LinkageError ignored){return false;}
        finally{if(started!=0)scanNanos+=System.nanoTime()-started;}
    }
    private static boolean presentList(Object value){return value instanceof List<?> && !((List<?>)value).isEmpty();}
    private static Long number(Object value){return value instanceof Number && ((Number)value).longValue()>=0?((Number)value).longValue():null;}
    private static String string(Object value){return value instanceof String?(String)value:"";}
    public static void show(Context context) {
        LoadedCommentSearchHook hook=active;
        if(hook==null){toast(context,"当前版本没有可用的评论面板");return;}
        synchronized(hook){hook.cancelRequest();hook.open(context);}
    }
    static boolean locateBookmark(Context ctx,String uid,String aid,String cid){
        LoadedCommentSearchHook hook=active;if(hook==null)return false;
        synchronized(hook){try{
            if(!uid.equals(hook.account)||!aid.equals(hook.work)||!hook.sample(false,ReadCause.BOOKMARK))return false;
            for(LoadedCommentIndex.Row row:hook.index.find(""))if(cid.equals(row.id)&&row.position>=0)
                return hook.current.jump(hook.panel.get(),row.position);
        }catch(Exception|LinkageError ignored){}return false;}
    }

    /** Opens the existing comment button once, then searches only this screen/account/work's rendered rows. */
    public static void request(Context context,String awemeId,BooleanSupplier isCurrent,BooleanSupplier openComments) {
        if(context==null)return;
        LoadedCommentSearchHook hook=active;
        if(hook==null){toast(context,"当前版本没有可用的评论面板");return;}
        if(Looper.myLooper()!=Looper.getMainLooper()) {
            hook.main.post(()->{if(active==hook)hook.begin(context,awemeId,isCurrent,openComments);});
        } else hook.begin(context,awemeId,isCurrent,openComments);
    }
    private synchronized void begin(Context context,String awemeId,BooleanSupplier isCurrent,BooleanSupplier opener) {
        if(active!=this)return;
        Activity screen=activity(context);
        if(!enabled){cancelRequest();toast(context,"请先开启已加载评论查找");return;}
        if(screen==null || !alive(screen) || !LoadedCommentIndex.id(awemeId) || isCurrent==null || opener==null){
            cancelRequest();toast(context,"当前页面无法查找作品评论");return;
        }
        try {
            String uid=owner();
            if(!LoadedCommentIndex.id(uid)){cancelRequest();toast(context,"无法确认当前抖音账号");return;}
            if(!isCurrent.getAsBoolean()){cancelRequest();toast(context,"作品已切换，请重试");return;}
            if(awaiting!=null)main.removeCallbacks(awaiting);
            CommentSearchRequest.Ticket r=requests.begin(uid,awemeId,screen,SystemClock.elapsedRealtime());
            awaiting=()->checkRequest(r,screen,isCurrent,opener);
            awaiting.run();
        } catch(Exception | LinkageError failure) {cancelRequest();toast(context,"当前评论面板暂不可用");}
    }
    private synchronized void checkRequest(CommentSearchRequest.Ticket r,Activity screen,
                                           BooleanSupplier isCurrent,BooleanSupplier opener) {
        if(!requests.pending(r))return;
        try {
            String uid=owner();
            boolean sourceCurrent=enabled && active==this && alive(screen) && isCurrent.getAsBoolean();
            Object f=panel.get();
            if(!sourceCurrent || !r.account.equals(uid) || current==null || !r.work.equals(work)
                    || !uid.equals(account) || f==null || HostTargets.invoke(f,"getActivity")!=screen
                    || !work.equals(current.id.invoke(f))) f=null;
            boolean visible=f!=null && Boolean.TRUE.equals(current.visible.invoke(f));
            boolean ready=visible && sample(reset) && (index.size()>0 || emptyRefresh || current.hasEmptySnapshot(f));
            // onShow can precede isShowing. If this request has seen onShow, never click the opener again.
            Object observed=visible || requests.bound(f) ? f : null;
            switch(requests.step(r,uid,sourceCurrent,SystemClock.elapsedRealtime(),observed,ready)) {
                case OPEN_COMMENTS:
                    boolean accepted=opener.getAsBoolean();
                    if(!requests.pending(r))return;
                    requests.opened(r,accepted);
                    if(!accepted){cancelRequest();toast(screen,"当前作品没有可用的评论入口，请重试");return;}
                    break;
                case WAIT: break;
                case SHOW:
                    cancelRequest();
                    if(dialog==null || !dialog.isShowing())openReady(screen);
                    return;
                case TIMEOUT:
                    cancelRequest();toast(screen,"评论尚未加载或该面板不支持查找，请稍后重试");return;
                case CANCEL: cancelRequest();return;
                default: return;
            }
            if(requests.pending(r))main.postDelayed(awaiting,120);
        } catch(Exception | LinkageError failure) {
            if(requests.pending(r)){cancelRequest();if(alive(screen))toast(screen,"未能打开评论查找，请重试");}
        }
    }
    private void cancelRequest(){
        requests.cancel();if(awaiting!=null)main.removeCallbacks(awaiting);awaiting=null;
    }
    private static boolean alive(Activity a){return !a.isFinishing()&&!a.isDestroyed();}
    private static Activity activity(Context ctx){
        for(int i=0;ctx instanceof ContextWrapper && i<24;i++){
            if(ctx instanceof Activity)return (Activity)ctx;
            ctx=((ContextWrapper)ctx).getBaseContext();
        }
        return null;
    }
    static boolean canReturnToSegments() {
        LoadedCommentSearchHook hook = active;
        if (hook == null) return false;
        synchronized (hook) {
            return hook.segmentPosition != null && hook.enabled && hook.sample(hook.reset)
                    && hook.hasSavedSegment();
        }
    }
    private boolean hasSavedSegment() {
        MiuixCommentSearch.Position p = segmentPosition;
        if (p == null || p.getGroupTime() == null) return false;
        for (LoadedCommentIndex.Row row : index.find(p.getQuery().trim(), p.getMedia(),
                p.getAuthor(), p.getDigged(), p.getOrder())) {
            for (long time : row.times) if (time == p.getGroupTime()) return true;
        }
        segmentPosition = null;
        return false;
    }
    static boolean available(Object comment) {
        LoadedCommentSearchHook hook=active;
        if(hook==null || !hook.enabled || comment==null)return false;
        synchronized(hook){
            try {return hook.aid.getDeclaringClass().isInstance(comment) && hook.work.equals(hook.aid.get(comment)) && hook.valid();}
            catch(Exception | LinkageError unavailable){return false;}
        }
    }
    private void open(Context ctx) {
        if(!enabled){toast(ctx,"请先开启已加载评论查找");return;}
        if(!sample(reset)){toast(ctx,"请先打开当前作品的评论面板，等待评论加载后重试");return;}
        openReady(ctx);
    }
    private void openReady(Context ctx) {
        if(dialog!=null)dialog.dismiss();
        long token=index.token();
        MiuixCommentSearch view=new MiuixCommentSearch(ctx,q->{synchronized(this){
            if(token==index.token() && redraw!=null)redraw.run();}},
            id->{synchronized(this){if(token==index.token()&&dialog!=null)locate(ctx,token,id,dialog);}},
            ()->loadPage(token));
        view.setTranscriptSearch(transcripts);
        if (hasSavedSegment()) {
            view.restore(segmentPosition);
            segmentPosition = null;
        }
        AlertDialog d=new MiuixDialogBuilder(ctx,true).setTitle("查找评论").setView(view.getView()).setNegativeButton("关闭",null).create();
        d.setOnDismissListener(v->{synchronized(this){
            view.close();
            if(dialog==d){closeSummary();displayedMatches=Collections.emptyList();dialog=null;search=null;redraw=null;loadDeadline=0;pageTimedOut=false;main.removeCallbacks(checkDialog);}
        }});
        view.setSummaryAction(() -> previewSummary(ctx, token, d));
        view.setQuestionAction(() -> previewQuestion(ctx, token, d));
        view.setSeekAction(millis -> seekSegment(ctx, token, d, millis));
        if (native413) view.setThreadAction(id -> openThread(ctx, token, d, id));
        dialog=d;search=view;loadDeadline=0;pageTimedOut=false;
        // The host worker can replace this panel while its render callback or a Compose input callback is queued.
        redraw=()->{synchronized(this){
            if(token!=index.token()||search!=view||dialog!=d)return;
            String q=view.query().trim().toLowerCase(Locale.ROOT);
            List<LoadedCommentIndex.Row> matches=index.find(q,view.mediaMask(),view.authorOnly(),view.diggedOnly(),view.sortOrder());
            displayedMatches=Collections.unmodifiableList(matches);
            Set<String> roots = new HashSet<>();
            boolean hasTranslation = false;
            List<LoadedCommentIndex.Row> loaded = index.find("");
            for (LoadedCommentIndex.Row row : loaded) {
                if (row.position < 0) continue;
                if (!row.root.isEmpty()) roots.add(row.root);
                if (!row.translation.isEmpty()) hasTranslation = true;
            }
            view.setTranslationSearch(hasTranslation);
            ArrayList<MiuixCommentSearch.Entry> entries=new ArrayList<>(matches.size());
            Map<String,MiuixCommentSearch.Entry> marked = new HashMap<>();
            for(LoadedCommentIndex.Row row:matches) {
                String title=row.root.isEmpty()?"评论":row.position<0?"楼中楼回复（已收起）":"楼中楼回复";
                boolean canThread=native413 && row.position>=0 && (!row.root.isEmpty() || roots.contains(row.id));
                MiuixCommentSearch.Entry entry = entry(row, title, q, canThread, false);
                entries.add(entry);
                if (row.position >= 0 && row.times.length != 0) marked.put(row.id,entry);
            }
            List<MiuixCommentSearch.Segment> segments = new ArrayList<>();
            if (!marked.isEmpty()) {
                CommentSegments.group(matches).forEach((time,rows) -> {
                    List<MiuixCommentSearch.Entry> group = new ArrayList<>(rows.size());
                    for (LoadedCommentIndex.Row row : rows) group.add(marked.get(row.id));
                    segments.add(new MiuixCommentSearch.Segment(time,PlaybackBookmarkStore.time(time),group));
                });
                FeedGestureToolsHook.CommentPlayback playback = playback();
                view.setSeekDuration(playback == null ? 0 : playback.availableDuration());
            }
            view.setSegments(segments,marked.size());
            renderedPage=lastPageState();
            boolean capped=index.size()>=LoadedCommentIndex.LIMIT || sampledAdapterCount>=LoadedCommentIndex.SCAN_LIMIT;
            boolean busy=loadDeadline!=0||renderedPage==PageState.BUSY;
            String caption=capped?"已达查找上限":busy?"正在加载…":renderedPage==PageState.MORE?
                    (pageTimedOut?"重试加载":"加载更多评论"):renderedPage==PageState.END?"没有更多评论":"暂不能加载";
            view.render(String.format(Locale.ROOT,"已查 %d 条已加载评论，命中 %d 条%s",index.size(),matches.size(),
                    index.partial()?"（已达保留上限，部分未纳入）":""),entries,
                    !capped&&!busy&&renderedPage==PageState.MORE,busy,caption);
            if (view.threadId() != null) renderThread(view, loaded, view.threadId());
        }};
        redraw.run();d.show();main.removeCallbacks(checkDialog);main.postDelayed(checkDialog,400);
    }

    private static MiuixCommentSearch.Entry entry(LoadedCommentIndex.Row row, String title, String query,
                                                  boolean canThread, boolean full) {
        boolean translated = row.translationHit(query);
        String original = !row.text.isEmpty() ? row.text : row.asr;
        String visible = full ? (translated ? row.translation : original) : row.match(query);
        if (visible.isEmpty()) visible = (row.media & 1) != 0 ? "图片评论" : (row.media & 2) != 0
                ? "语音评论" : (row.media & 4) != 0 ? "视频评论" : "查看原评论";
        String other = translated ? row.text : row.translation;
        return new MiuixCommentSearch.Entry(row.id, title, visible, translated,
                other.equals(visible) ? "" : other, canThread);
    }

    private synchronized void openThread(Context ctx, long token, AlertDialog d, String id) {
        if (dialog != d || !d.isShowing() || search == null || !samePanel(token)) return;
        if (!sample(false)) { toast(ctx, "评论面板已变化，请重新查找"); return; }
        redraw.run();
        renderThread(search, index.find(""), id);
        if (search.threadId() == null) toast(ctx, "这条评论已收起或不在当前面板中");
    }

    private static void renderThread(MiuixCommentSearch view, List<LoadedCommentIndex.Row> loaded, String id) {
        List<MiuixCommentSearch.ThreadRow> rows = new ArrayList<>();
        String query = view.query().trim().toLowerCase(Locale.ROOT);
        for (LoadedCommentThread.Item item : LoadedCommentThread.build(loaded, id)) {
            LoadedCommentIndex.Row row = item.row();
            String title = row.author.isEmpty() ? "第 " + (rows.size() + 1) + " 条" : row.author;
            if (item.depth() == 0) title += " · 主评论";
            else if (item.replyTo().isEmpty()) title += " · 上文未加载";
            else title += " 回复 " + item.replyTo();
            rows.add(new MiuixCommentSearch.ThreadRow(entry(row, title, query, false, true),
                    item.depth(), Boolean.TRUE.equals(row.authorPublished)));
        }
        view.setThread(id, rows);
    }

    private synchronized boolean samePanel(long token) {
        if (!enabled || closed || token != index.token()) return false;
        try { return valid(); }
        catch (Exception | LinkageError unavailable) { return false; }
    }

    private synchronized void seekSegment(Context ctx, long token, AlertDialog d, long millis) {
        if (d != dialog || !d.isShowing() || search == null || !samePanel(token)) return;
        MiuixCommentSearch.Position resume = search.position(millis);
        if (resume == null || !sample(false)) { toast(ctx, "评论已变化，请重新查找"); return; }
        List<LoadedCommentIndex.Row> matches = index.find(search.query().trim(), search.mediaMask(),
                search.authorOnly(), search.diggedOnly(), search.sortOrder());
        if (!CommentSegments.group(matches).containsKey(millis)) {
            redraw.run();
            toast(ctx, "该时间点已不在当前结果中");
            return;
        }
        if (!FeedGestureToolsHook.seekComment(panelActivity(), account, work, millis, () -> samePanel(token))) {
            redraw.run();
            toast(ctx, "暂时无法定位该片段");
            return;
        }
        if (samePanel(token)) segmentPosition = resume;
        d.dismiss();
    }

    private void invalidatePreview() {
        Context ctx = summaryDialog.getContext();
        closeSummary("settings_changed");
        toast(ctx, "模型或提示词已变化，请重新预览");
    }

    private static LoadedCommentAiSettings previewSettings(Context ctx, boolean question) {
        try { return new LoadedCommentAiSettings(new HostSettingsStore(ctx), question); }
        catch (IllegalArgumentException | IllegalStateException unavailable) {
            toast(ctx, "请在“评论相关”中选择可用的评论总结与提问模型");
            return null;
        }
    }

    private LoadedCommentQuestion.Scope questionScope() {
        return new LoadedCommentQuestion.Scope(search.query().trim(), search.mediaMask(), search.authorOnly(),
                search.diggedOnly(), search.sortOrder(), search.activeSegmentMillis());
    }

    private static MiuixCommentQuestion.Preview questionPreview(LoadedCommentQuestion selection) {
        return new MiuixCommentQuestion.Preview(selection.coverage(), selection.aliases());
    }

    private synchronized void previewQuestion(Context ctx, long token, AlertDialog parentDialog) {
        if (!ownsSummary(token, parentDialog) || search == null) return;
        LoadedCommentQuestion selection;
        try {
            selection = new LoadedCommentQuestion(questionScope(), displayedMatches);
        } catch (org.json.JSONException invalid) {
            toast(ctx, "评论正文无法生成预览");
            return;
        }
        if (selection.candidates.isEmpty()) {
            toast(ctx, "没有可提问的评论正文。" + selection.coverage());
            return;
        }
        LoadedCommentAiSettings guard = previewSettings(ctx, true);
        if (guard == null) return;
        List<String> texts = new ArrayList<>();
        Set<Integer> clipped = new HashSet<>();
        for (LoadedCommentIndex.Row row : selection.candidates) {
            if (row.clipped()) clipped.add(texts.size());
            texts.add(row.text);
        }
        MiuixCommentQuestion view = new MiuixCommentQuestion(ctx, guard.profileName, selection.scope.label(), texts,
                selection.initialLimit, questionPreview(selection), clipped, at -> {
                    try {
                        if (!selection.toggle(at)) toast(ctx, "超过单次上限，请先取消勾选部分正文");
                    } catch (org.json.JSONException invalid) {
                        toast(ctx, "无法更新正文预览");
                    }
                    return questionPreview(selection);
                });
        closeSummary();
        AlertDialog preview = new MiuixDialogBuilder(ctx, true).setTitle("问这些评论").setView(view.getView())
                .setNegativeButton("取消", null).setPositiveButton("确认发送", null).show();
        summaryDialog = preview;
        previewSettings = guard;
        preview.setOnDismissListener(ignored -> {
            synchronized (this) { if (summaryDialog == preview) closeSummary(); }
        });
        preview.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(ignored -> {
            synchronized (this) {
                if (summaryDialog != preview || !preview.isShowing()) return;
                String question = view.question();
                if (question.isEmpty()) { toast(ctx, "请输入问题"); return; }
                if (selection.snapshot().sample.isEmpty()) { toast(ctx, "请勾选评论正文"); return; }
                if (!ownsSummary(token, parentDialog) || !guard.current() || search == null
                        || !sample(false) || !selection.stillValid(questionScope(), index)) {
                    closeSummary();
                    if (redraw != null) redraw.run();
                    toast(ctx, "评论、筛选或 AI 设置已变化，请重新预览");
                    return;
                }
                requestSummary(ctx, token, parentDialog, selection.snapshot(), selection.coverage(), question, guard);
            }
        });
    }

    private synchronized void previewSummary(Context ctx, long token, AlertDialog parentDialog) {
        if (!ownsSummary(token, parentDialog) || !sample(false)) return;
        try {
            LoadedCommentSummary snapshot = new LoadedCommentSummary(index.find(""));
            if (snapshot.sample.isEmpty()) { toast(ctx, "没有可总结的评论正文"); return; }
            LoadedCommentAiSettings guard = previewSettings(ctx, false);
            if (guard == null) return;
            String coverage = snapshot.coverage(index.size());
            closeSummary();
            AlertDialog preview = new MiuixDialogBuilder(ctx, true).setTitle("发送评论正文给模型？")
                    .setMessage(coverage + "\n将发送正文给 " + guard.profileName + "。每条评论只附临时编号。")
                    .setNegativeButton("取消", null)
                    .setPositiveButton("生成总结", (d, which) -> {
                        synchronized (this) {
                            if (summaryDialog != d || !ownsSummary(token, parentDialog) || !guard.current()
                                    || !sample(false) || !snapshot.sample.values().stream().allMatch(index::stillVisible)) {
                                toast(ctx, "评论或 AI 设置已变化，请重新预览");
                                return;
                            }
                            requestSummary(ctx, token, parentDialog, snapshot, coverage, null, guard);
                        }
                    }).show();
            summaryDialog = preview;
            previewSettings = guard;
            preview.setOnDismissListener(ignored -> {
                synchronized (this) { if (summaryDialog == preview) closeSummary(); }
            });
        } catch (org.json.JSONException invalid) { toast(ctx, "评论正文无法生成预览"); }
    }

    private void requestSummary(Context ctx, long token, AlertDialog parentDialog, LoadedCommentSummary snapshot,
                                String coverage, String question, LoadedCommentAiSettings guard) {
        closeSummary();
        boolean asking = question != null;
        ChatCompletionClient client = new ChatCompletionClient();
        var progress = new ChatCompletionClient.ReportProgress(guard.models.selected());
        AlertDialog waiting = new MiuixDialogBuilder(ctx, true).setTitle(asking ? "正在回答问题" : "正在总结评论")
                .setMessage(LoadedCommentSummary.progressText(coverage, progress))
                .setNegativeButton("取消", (d, which) -> {
                    synchronized (this) { if (summaryDialog == d) closeSummary("user_cancelled"); }
                }).show();
        waiting.setCanceledOnTouchOutside(false);
        summaryClient = client;
        summaryProgress = progress;
        summaryCoverage = coverage;
        summaryDialog = waiting;
        previewSettings = guard;
        waiting.setOnDismissListener(ignored -> {
            synchronized (this) { if (summaryDialog == waiting) closeSummary("waiting_dismissed"); }
        });
        try {
            summaryTask = summaries.submit(() -> {
                try {
                    if (Thread.currentThread().isInterrupted()) return;
                    if (!guard.current()) {
                        main.post(() -> { synchronized (this) { if (summaryDialog == waiting) invalidatePreview(); } });
                        return;
                    }
                    var result = snapshot.parse(client.replyLoadedComments(asking ? question : "总结这批评论",
                            guard.models, LoadedCommentSummary.instruction(asking, guard.prompt), snapshot.evidence, progress));
                    main.post(() -> {
                        synchronized (this) {
                            if (summaryDialog != waiting || !waiting.isShowing()) return;
                            if (!ownsSummary(token, parentDialog)) { closeSummary("panel_changed"); return; }
                            if (!guard.current()) { invalidatePreview(); return; }
                            closeSummary("answer_validated");
                            Map<String, String> links = snapshot.links(result.optJSONArray("references"));
                            List<String> ids = new ArrayList<>(links.keySet());
                            String body = coverage + "\n\n" + (asking ? question + "\n\n" : "") + result.optString("summary");
                            Map<String, String> aliases = new HashMap<>();
                            snapshot.sample.forEach((alias, row) -> aliases.put(row.id, alias));
                            List<String> labels = new ArrayList<>();
                            for (String id : ids) labels.add(aliases.get(id) + " · " + links.get(id));
                            summaryDialog = MiuixCommentQuestion.showAnswer(ctx, asking ? "评论回答" : "已加载评论总结",
                                    body, labels, (answer, which) -> {
                                synchronized (this) {
                                    String id = ids.get(which);
                                    if (summaryDialog == answer && answer.isShowing() && ownsSummary(token, parentDialog))
                                        locate(ctx, token, id, parentDialog, snapshot.sample.get(aliases.get(id)));
                                }
                            });
                            summaryDialog.setOnDismissListener(d -> {
                                synchronized (this) { if (summaryDialog == d) closeSummary(); }
                            });
                        }
                    });
                } catch (Exception failure) {
                    main.post(() -> {
                        synchronized (this) {
                            if (summaryDialog == waiting) {
                                closeSummary("request_failed");
                                if (ownsSummary(token, parentDialog)) toast(ctx, LoadedCommentSummary.failureMessage(failure));
                            }
                        }
                    });
                }
            });
        } catch (RejectedExecutionException busy) { closeSummary("busy");toast(ctx, "已有评论分析任务，请稍后重试"); }
    }

    private boolean ownsSummary(long token, AlertDialog parentDialog) {
        if (index.token() != token || dialog != parentDialog || !parentDialog.isShowing()) return false;
        try { return valid(); }
        catch (Exception | LinkageError unavailable) { return false; }
    }

    private void closeSummary() { closeSummary("panel_changed"); }

    private void closeSummary(String reason) {
        if (summaryProgress != null) {
            DouAiLog.event("comment_ai", "loaded_comment_summary", reason, "phase=" + summaryProgress.phase()
                    + ";elapsed_s=" + summaryProgress.elapsedSeconds() + ";chars=" + summaryProgress.chars());
        }
        summaryProgress = null;
        summaryCoverage = null;
        ChatCompletionClient client = summaryClient;
        Future<?> task = summaryTask;
        AlertDialog child = summaryDialog;
        previewSettings = null;
        summaryClient = null;
        summaryTask = null;
        summaryDialog = null;
        if (client != null) client.cancelCurrentRequest();
        if (task != null) { task.cancel(true); summaries.purge(); }
        if (child != null) {
            if (Looper.myLooper() == Looper.getMainLooper()) child.dismiss();
            else main.post(child::dismiss);
        }
    }
    private synchronized void loadPage(long token){
        if(token!=index.token()||dialog==null||!dialog.isShowing()||loadDeadline!=0)return;
        try{
            if(!valid()){clear();return;}
            if(index.size()>=LoadedCommentIndex.LIMIT||sampledAdapterCount>=LoadedCommentIndex.SCAN_LIMIT)return;
            pageRequest++;renderedRequest=0;loadDeadline=SystemClock.elapsedRealtime()+10_000;pageTimedOut=false;
            if(current.page(panel.get(),true)!=PageState.MORE)loadDeadline=0;
        }catch(Exception | LinkageError failure){loadDeadline=0;pageTimedOut=true;}
        if(redraw!=null)redraw.run();
    }
    private synchronized void locate(Context ctx,long token,String wanted,AlertDialog d){
        locate(ctx,token,wanted,d,null);
    }
    private synchronized void locate(Context ctx,long token,String wanted,AlertDialog d,LoadedCommentIndex.Row expected){
        try{
            if(index.token()!=token || !sample(reset)){d.dismiss();toast(ctx,"评论面板已变化，请重新查找");return;}
            List<LoadedCommentIndex.Row> loaded = index.find("");
            if (search != null && search.threadId() != null && LoadedCommentThread.build(loaded, search.threadId())
                    .stream().noneMatch(item -> wanted.equals(item.row().id))) {
                redraw.run();
                toast(ctx, "这条回复已收起或不在本串中");
                return;
            }
            for(LoadedCommentIndex.Row r:loaded) if(r.id.equals(wanted)){
                if(expected!=null && !index.stillVisible(expected)){
                    toast(ctx,"原评论已变化，请重新查找");return;
                }
                if(r.position>=0 && current.jump(panel.get(),r.position)){
                    if (search != null) segmentPosition = search.position();
                    d.dismiss();return;
                }
                Uri uri=new Uri.Builder().scheme("aweme").authority("aweme").appendPath("detail").appendPath(work).appendQueryParameter("cid",wanted).build();
                d.dismiss();ctx.startActivity(new Intent(Intent.ACTION_VIEW,uri).setPackage("com.ss.android.ugc.aweme"));
                toast(ctx,"已请求打开评论；若只显示作品或根评论，请手动展开");return;
            }
            toast(ctx,"这条评论已不在当前结果中");
        }catch(Exception | LinkageError ignored){toast(ctx,"暂时无法定位这条评论");}
    }
    private static void toast(Context ctx,String s){Toast.makeText(ctx,s,Toast.LENGTH_SHORT).show();}
    @Override public synchronized void close(){
        AlertDialog closingDialog=dialog;
        List<AlertDialog> pendingDialogs=new ArrayList<>(configurationDialogs);
        configurationDialogs.clear();configurationTranscriptRefresh=false;
        closed=true;configurationActions.cancel();enabled=false;cancelRequest();clear();if(active==this)active=null;
        for(AlertDialog pendingDialog:pendingDialogs)if(pendingDialog!=closingDialog)main.post(()->{
            try{pendingDialog.dismiss();}catch(RuntimeException ignored){}
        });
        for(XposedInterface.HookHandle h:handles)try{h.unhook();}catch(RuntimeException ignored){}
        handles.clear();
    }
}
