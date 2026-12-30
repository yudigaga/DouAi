package com.douai.module.feature;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.annotations.SerializedName;
import java.util.List;
import java.util.Map;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35)
public final class CommentAi417EventsTest {
    public static class Request {
        public String J = "c1", z = "comment_ai_analysis_first_default";
        public Map<String, String> C = Map.of();
        public Object D;
    }
    public static final class Turn {
        public Request A;
        public String v = "c1";
        public int z = 1;
    }
    public static final class Book { public Turn A = new Turn(); }
    public interface Event {}
    public interface Factory { Object make(); }
    public static class Stream implements Event {
        public String v, B;
        public int z;
        public Object A;
    }
    public static class Done implements Event {
        public String v;
        public int z;
    }
    static final class Command { JsonObject display; }
    static final class Message { @SerializedName("display") Display v; }
    static final class Display { @SerializedName("generation_spans") List<Span> z; }
    static final class Span { @SerializedName("text") Text K; }
    static final class Text { @SerializedName("content") String v; }

    private static CommentAi417Events events() throws Exception {
        return new CommentAi417Events(Request.class, Book.class, Event.class, Object.class, Stream.class, Done.class);
    }

    @Test public void emptyEntryQueriesAreLimitedToTheFourNativeSummarySources() throws Exception {
        var protocol=events();
        var param=new Request();
        for(String trigger:List.of("comment_ai_analysis_first_default","trans_layer_panel_ask_ai_first_default",
                "video_summary_button_first_default","player_top_right_first_default")){
            param.z=trigger;
            assertEquals("总结这条内容",protocol.question(param,""));
        }
        param.C=Map.of("assistant_keep_alive_query_text"," ", "keep_alive_query_text","重点是什么", "summary_query_text","总结");
        assertEquals("重点是什么",protocol.question(param,""));
        assertEquals("下一步呢",protocol.question(param,"下一步呢"));
        param.z="input";
        assertNull(protocol.question(param,""));
        param.D=new Object();
        assertNull(protocol.question(param,"看这张图片"));
    }

    @Test public void retrySameRankAndSwitchingConversationsRejectLateEvents() throws Exception {
        var protocol=events();
        Book book=new Book();
        Request first=new Request();
        book.A.A=first;
        assertTrue(protocol.owns(book,first,"c1",1));
        book.A.A=new Request();
        assertFalse(protocol.owns(book,first,"c1",1));
        assertTrue(protocol.owns(book,book.A.A,"c1",1));
        book.A.z=2;
        assertFalse(protocol.owns(book,book.A.A,"c1",1));
        book.A.v="c2";
        assertFalse(protocol.owns(book,book.A.A,"c1",2));
        assertFalse(protocol.owns(book,book.A.A,"c2",2));
        book.A=null;
        assertFalse(protocol.owns(book,first,"c1",1));
    }

    @Test public void nativeEventObjectsCarryIndependentNewAppendReplaceAndFinishPayloads() throws Exception {
        var protocol=events();
        Object kind=new Object();
        protocol.bind(Factory.class.getMethod("make"),(Factory)Stream::new,(Factory)Done::new,kind);
        CommentAiNativeStream writer=new CommentAiNativeStream("c1",2,"追问","answer-2");
        Stream first=(Stream)protocol.card("c1",2,kind,writer.firstFrame().toString());
        Stream append=(Stream)protocol.card("c1",2,kind,writer.update("schema",false).toString());
        Stream corrected=(Stream)protocol.card("c1",2,kind,writer.update("最终回答",true).toString());
        assertNotSame(first,append);
        assertSame(kind,first.A);
        assertEquals("c1",append.v);
        assertEquals(2,append.z);
        assertTrue(first.B.contains("NewCard"));
        assertTrue(corrected.B.contains("Replace"));
        Gson gson=new Gson();
        JsonObject payload=gson.fromJson(append.B,JsonObject.class).getAsJsonArray("data").get(0).getAsJsonObject();
        assertEquals("Append",payload.get("cmd").getAsString());
        Command command=gson.fromJson(payload,Command.class);
        var fromJson=Gson.class.getMethod("fromJson",String.class,Class.class);
        CommentAiAnalysisHook.validateNativeAppend(command,gson,fromJson,Message.class,true);
        command.display=new JsonObject();
        assertThrows(IllegalStateException.class,()->CommentAiAnalysisHook.validateNativeAppend(command,gson,fromJson,Message.class,true));
        Done done=(Done)protocol.finish("c1",2);
        assertEquals(2,done.z);
        assertEquals("c1",done.v);
    }
}
