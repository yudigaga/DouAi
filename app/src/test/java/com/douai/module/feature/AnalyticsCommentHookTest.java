package com.douai.module.feature;

import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import com.douai.module.analytics.LocalAnalytics;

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

import io.github.libxposed.api.XposedInterface;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = 35)
public final class AnalyticsCommentHookTest {
    private final LocalAnalytics store = LocalAnalytics.get(RuntimeEnvironment.getApplication());
    private final List<BehaviorHookGroup> groups = new ArrayList<>();
    private final Map<String,XposedInterface.Hooker> hooks = new HashMap<>();
    private final Request request = new Request();
    private final Presenter panel = new Presenter(request);
    private String first;

    @Before public void setup() {
        store.clear();
        store.setEnabled(true);
        AnalyticsCommentHook.install(framework(),new ClassLoader(getClass().getClassLoader()){
            @Override public Class<?> loadClass(String name) throws ClassNotFoundException {
                return switch(name) {
                    case "com.ss.android.ugc.aweme.comment.commentinputmanager.presenter.PublishPresenter" -> Presenter.class;
                    case "com.ss.android.ugc.aweme.comment.data.publish.CommentPublishRequest" -> Request.class;
                    case "com.ss.android.ugc.aweme.comment.model.Comment" -> Comment.class;
                    case "X.0cgk" -> Model.class;
                    case "X.0ch8" -> Click.class;
                    case "X.0cgs" -> Response.class;
                    case "X.0cSn" -> Replies.class;
                    case "X.0cUV" -> RetryCache.class;
                    default -> super.loadClass(name);
                };
            }
        },store,groups,message->fail(message));
        first=visit("100");
    }

    @After public void teardown() {
        groups.forEach(BehaviorHookGroup::close);
        store.setEnabled(false);
        store.clear();
        store.close();
    }

    @Test public void textAndAttachmentResultsKeepTheOriginalVisitEvenAfterReturningToTheWork() throws Throwable {
        Model text=new Model(), audio=new Model();
        send(panel,"send_icon",text);
        click(panel,"keyboard_send",audio,()->false);
        assertTrue(records().isEmpty());
        visit("200");
        dispatch(request,audio);
        assertNotEquals(first,visit("100"));
        success(request,audio,new Comment("401"));
        success(request,text,new Comment("402"));
        success(request,audio,new Comment("401"));
        assertEquals(List.of(first+":work_comment:manual",first+":work_comment:manual"), records());
    }

    @Test public void manualRootAndNestedRepliesAreValidatedAgainstTheOriginalTarget() throws Throwable {
        Model reply=new Model();
        reply.p=new Comment("301");
        send(panel,"send_icon",reply);
        success(request,reply,new Comment("402","301","0"));
        Model nested=new Model();
        nested.p=new Comment("302","301","0");
        send(panel,"keyboard_send",nested);
        success(request,nested,new Comment("403","301","302"));
        for(Comment mismatch:List.of(new Comment("404","301","303"),new Comment("405","300","302"),
                new Comment("406"),new Comment("407","301","0"))){
            Model wrong=new Model();
            wrong.p=nested.p;
            send(panel,"send_icon",wrong);
            success(request,wrong,mismatch);
        }
        assertEquals(List.of(first+":work_reply:manual",first+":work_reply:manual"),records());
    }

    @Test public void automationAndUnverifiedOriginsDoNotBecomeManualActions() throws Throwable {
        Model auto=new Model();
        auto.n="douai_auto";
        direct(request,auto);
        success(request,auto,new Comment("501"));
        Model reply=new Model();
        reply.n="douai_comment_reply";
        reply.p=new Comment("303");
        direct(request,reply);
        success(request,reply,new Comment("502","303","0"));
        Model direct=new Model();
        direct(request,direct);
        success(request,direct,new Comment("503"));
        Model unknown=new Model();
        send(panel,"other",unknown);
        success(request,unknown,new Comment("504"));
        assertEquals(List.of(first+":work_comment:automatic", first+":work_reply:automatic",
                first+":work_comment:unknown",first+":work_comment:unknown"),records());
    }

    @Test public void samePresenterCanReuseItsRequestWithoutCrossingCallbacks() throws Throwable {
        Model a=new Model(), b=new Model();
        send(panel,"send_icon",a);
        send(panel,"send_icon",b);
        call(request,"LJ",a,new Exception("failed"));
        success(request,a,new Comment("701"));
        success(new Request(),b,new Comment("702"));
        success(request,b,new Comment("703"));
        success(request,b,new Comment("704"));
        Model retry=new Model();
        send(panel,"send_icon",retry);
        success(request,retry,new Comment("703"));
        assertEquals(List.of(first+":work_comment:manual"),records());
    }

    @Test public void retryAfterFailureKeepsTheOriginalVisitAndCountsOnlyOneAcknowledgedCid() throws Throwable {
        Model model=new Model();
        send(panel,"send_icon",model);
        call(request,"LJ",model,new Exception("offline"));
        success(request,model,new Comment("700"));
        assertTrue(records().isEmpty());
        visit("200");
        retry(new Comment("local"),model,model,request);
        call(request,"LJ",model,new Exception("offline"));
        assertTrue(records().isEmpty());
        visit("100");
        retry(new Comment("local"),model,model,request);
        success(request,model,new Comment("701"));
        success(request,model,new Comment("702"));
        retry(new Comment("local"),model,model,request);
        success(request,model,new Comment("703"));
        Model duplicate=new Model();
        send(panel,"keyboard_send",duplicate);
        success(request,duplicate,new Comment("701"));
        assertEquals(List.of(first+":work_comment:manual"),records());
    }

    @Test public void retriesDoNotPromoteAutomaticOrUnverifiedRepliesToManual() throws Throwable {
        for(String marker:List.of("douai_comment_reply","")){
            Model reply=new Model();
            reply.p=new Comment("302","301","0");
            reply.n=marker;
            direct(request,reply);
            call(request,"LJ",reply,new Exception("failed"));
            retry(new Comment("local","301","302"),reply,reply,request);
            success(request,reply,new Comment(marker.isEmpty()?"705":"704","301","302"));
        }
        assertEquals(List.of(first+":work_reply:automatic",first+":work_reply:unknown"),records());
    }

    @Test public void onlyTheFailedModelReturnedForTheRetryRowCanBeReactivated() throws Throwable {
        Model model=new Model();
        send(panel,"send_icon",model);
        call(request,"LJ",model,new Exception("failed"));
        dispatch(request,model);
        success(request,model,new Comment("706"));
        retry(new Comment("local"),new Model(),model,request);
        success(request,model,new Comment("707"));
        retry(new Comment("local"),model,model,new Request());
        success(request,model,new Comment("708"));
        Comment unrelated=new Comment("elsewhere");
        unrelated.awemeId="200";
        retry(unrelated,model,model,request);
        success(request,model,new Comment("709"));
        model.p=new Comment("303");
        retry(new Comment("local","303","0"),model,model,request);
        success(request,model,new Comment("710","303","0"));
        assertTrue(records().isEmpty());
    }

    @Test public void clearedFailuresAndUnobservedRetriesCannotCreateFreshAttribution() throws Throwable {
        Model model=new Model();
        send(panel,"keyboard_send",model);
        call(request,"LJ",model,new Exception("failed"));
        store.clear();
        visit("100");
        retry(new Comment("local"),model,model,request);
        success(request,model,new Comment("711"));
        Model unknown=new Model();
        retry(new Comment("local"),unknown,unknown,request);
        success(request,unknown,new Comment("712"));
        assertTrue(records().isEmpty());
    }

    @Test public void rejectedAndMismatchedResultsNeverConfirmAnAction() throws Throwable {
        Model upload=new Model();
        click(panel,"send_icon",upload,()->false);
        success(request,upload,new Comment("801"));
        Model mismatch=new Model();
        send(panel,"send_icon",mismatch);
        Comment other=new Comment("802");other.awemeId="200";
        success(request,mismatch,other);
        Model unverified=new Model();
        send(panel,"send_icon",unverified);
        Comment missing=new Comment("803");missing.awemeId=null;
        success(request,unverified,missing);
        Model mutated=new Model();
        send(panel,"send_icon",mutated);
        mutated.aid="200";
        success(request,mutated,new Comment("803"));
        Model bogus=new Model();
        bogus.p=new Comment("999");bogus.p.awemeId="200";
        send(panel,"send_icon",bogus);
        success(request,bogus,new Comment("804","999","0"));
        for(Response result:List.of(new Response(1,new Comment("805")),new Response(0,null),
                new Response(0,new Comment("0")),new Response(0,new Comment("806","310","0")))){
            Model model=new Model();
            send(panel,"send_icon",model);
            call(request,"LJIJI",result,model);
            success(request,model,new Comment("807"));
        }
        assertTrue(records().isEmpty());
    }

    @Test public void delayedSpeechCopyPreservesOnlyItsOriginalCheckedSubmission() throws Throwable {
        Model original=new Model(), copy=new Model();
        click(panel,"send_icon",original,()->{
            invoke(original,"LIZ",()->copy);
            return false;
        });
        visit("200");
        direct(request,copy);
        success(request,copy,new Comment("901"));
        assertEquals(List.of(first+":work_comment:manual"),records());
    }

    @Test public void keyboardCanUseOnlyItsMatchingCoveredVisitAndClearingInvalidatesTheTicket() throws Throwable {
        store.finishVisit(first,1000,"window_covered");
        Model other=new Model();other.aid="200";
        send(panel,"send_icon",other);
        Comment outside=new Comment("910");outside.awemeId="200";
        success(request,other,outside);
        Model covered=new Model();
        send(panel,"keyboard_send",covered);
        success(request,covered,new Comment("911"));
        assertEquals(List.of(first+":work_comment:manual"),records());
        Model pending=new Model();
        send(panel,"send_icon",pending);
        store.clear();
        visit("100");
        success(request,pending,new Comment("912"));
        assertTrue(records().isEmpty());
    }

    @Test public void hostExceptionsPropagateAndDoNotLeakTheNextClickOrigin() throws Throwable {
        Model broken=new Model();
        Exception error=new Exception("native error");
        assertSame(error,assertThrows(Exception.class,()->click(panel,"send_icon",broken,()->{throw error;})));
        success(request,broken,new Comment("601"));
        Model next=new Model();
        direct(request,next);
        success(request,next,new Comment("602"));
        assertEquals(List.of(first+":work_comment:unknown"),records());
    }

    private String visit(String id){
        return store.beginVisit(store.generation(),id,"short_video",null,"",List.of(),false,5000,"manual");
    }

    private void send(Presenter panel,String method,Model model) throws Throwable {
        click(panel,method,model,()->{dispatch(panel.f,model);return true;});
    }

    private void direct(Request owner, Model model) throws Throwable {
        invoke(owner,"LJIILLIIL",()->{dispatch(owner,model);return true;},model);
    }

    private void retry(Comment row,Model cached,Model submitted,Request owner) throws Throwable {
        invoke(panel,"LJIJJLI",()->{
            invoke(null,"cache.LJIILLIIL",()->cached,row);
            dispatch(owner,submitted);
            return null;
        },row);
    }

    private void click(Presenter panel,String method,Model model,Next next) throws Throwable {
        invoke(panel,"LJIILIIL",()->invoke(panel.f,"LJIILLIIL",next,model),new Click(method));
    }

    private void dispatch(Request owner,Model model) throws Throwable {
        invoke(owner,"LJII",Object::new,model);
    }

    private void success(Request owner,Model model,Comment comment) throws Throwable {
        call(owner,"LJIJI",new Response(0,comment),model);
    }

    private List<String> records(){
        store.snapshot(7);
        File file=new File(RuntimeEnvironment.getApplication().getNoBackupFilesDir(),"douai-analytics/usage.db");
        List<String> rows=new ArrayList<>();
        try(SQLiteDatabase db=SQLiteDatabase.openDatabase(file.getPath(),null,SQLiteDatabase.OPEN_READONLY);
            Cursor cursor=db.rawQuery("SELECT token,feature,source FROM actions WHERE stage='success' ORDER BY id",null)){
            while(cursor.moveToNext())rows.add(cursor.getString(0)+":"+cursor.getString(1)+":"+cursor.getString(2));
        }
        return rows;
    }

    private interface Next { Object run() throws Throwable; }
    private void call(Object receiver,String name,Object... args) throws Throwable {
        invoke(receiver,name,()->null,args);
    }

    private Object invoke(Object receiver,String name,Next next,Object... args) throws Throwable {
        XposedInterface.Hooker hooker=hooks.get(name);
        assertNotNull(name,hooker);
        return hooker.intercept((XposedInterface.Chain) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[]{XposedInterface.Chain.class},(proxy,method,values)->switch(method.getName()){
                    case "getThisObject" -> receiver;
                    case "getArg" -> args[(int)values[0]];
                    case "proceed" -> next.run();
                    default -> null;
                }));
    }

    private XposedInterface framework(){
        ClassLoader loader=getClass().getClassLoader();
        return (XposedInterface) Proxy.newProxyInstance(loader,new Class<?>[]{XposedInterface.class},(proxy,method,values)->{
            if(!method.getName().equals("hook"))return null;
            Method target=(Method) values[0];
            return Proxy.newProxyInstance(loader,new Class<?>[]{XposedInterface.HookBuilder.class},(builder,action,args)->{
                if(!action.getName().equals("intercept"))return builder;
                String key=target.getDeclaringClass()==RetryCache.class?"cache."+target.getName():target.getName();
                hooks.put(key,(XposedInterface.Hooker)args[0]);
                return Proxy.newProxyInstance(loader,new Class<?>[]{XposedInterface.HookHandle.class},(handle,op,params)->{
                    if(op.getName().equals("unhook"))hooks.remove(key);
                    return null;
                });
            });
        });
    }

    static final class Presenter {
        final Request f;
        Presenter(Request request){f=request;}
        public void LJIILIIL(Click click){}
        public void LJIJJLI(Comment comment){}
    }
    static final class RetryCache { public static Model LJIILLIIL(Comment comment){return null;} }
    record Click(String B) {}
    static final class Request {
        public boolean LJIILLIIL(Model model){return true;}
        public Object LJII(Object model){return null;}
        public void LJIJI(Response response,Model model){}
        public void LJ(Object model,Throwable error){}
    }
    public static final class Model {
        String n="",aid="100";
        Comment p;
        public String LIZIZ(){return aid;}
        public Model LIZ(){return new Model();}
        @Override public boolean equals(Object object){return object instanceof Model;}
        @Override public int hashCode(){return 1;}
    }
    public static final class Replies {
        public static String LJ(Comment target,Model model){
            if(target==null)return "0";
            return target.replyId.equals("0")?target.cid:target.replyId;
        }
        public static String LJFF(Comment target,Model model){
            return target==null||target.replyId.equals("0")?"0":target.cid;
        }
    }
    record Response(int status_code,Comment comment){}
    static final class Comment {
        String awemeId="100";
        final String cid,replyId,replyToReplyId;
        Comment(String id){this(id,"0","0");}
        Comment(String id,String root,String direct){cid=id;replyId=root;replyToReplyId=direct;}
    }
}
