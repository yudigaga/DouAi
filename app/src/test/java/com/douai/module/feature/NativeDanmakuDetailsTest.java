package com.douai.module.feature;

import org.junit.Before;
import org.junit.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;

import kotlin.ResultKt;
import kotlin.coroutines.Continuation;
import kotlin.coroutines.intrinsics.IntrinsicsKt;
import kotlinx.coroutines.Job;

import static org.junit.Assert.*;

public final class NativeDanmakuDetailsTest {
    private final ClassLoader loader = new ClassLoader(getClass().getClassLoader()) {
        @Override public Class<?> loadClass(String name) throws ClassNotFoundException {
            return switch (name) {
                case "X.0Kkg" -> Api.class;
                case "X.0Ksm" -> Response.class;
                case "X.1e9E" -> Danmaku.class;
                default -> super.loadClass(name);
            };
        }
    };
    private final List<String> ids = List.of("42", "41");
    private NativeDanmakuDetails details;
    private Api api;

    @Before public void setUp() throws Exception {
        api = new Api();
        Api.LIZ = api;
        details = new NativeDanmakuDetails(loader);
    }

    @Test public void immediateResponseMatchesBothItemAndDanmakuIdsAndPreservesStatus() throws Exception {
        Danmaku incoming = new Danmaku("42", "200", "回复");
        incoming.N = true;
        incoming.D = 3;
        api.request = callback -> new Response(List.of(new Danmaku("41", "100", "原弹幕"),
                new Danmaku("51", "300", "无关弹幕"), incoming));
        Map<String, NativeDanmakuDetails.Item> rows =
                details.fetch("900", List.of("42", "41", "42"), () -> true);
        assertEquals("900", api.aid);
        assertEquals(ids, api.ids);
        assertEquals(2, rows.size());
        assertEquals(new NativeDanmakuDetails.Item("42", "900", "200", "回复", 1200, 3, true), rows.get("42"));
        assertEquals("100", rows.get("41").uid());
        assertTrue(api.job.isCompleted());
        assertFalse(api.job.isCancelled());
    }

    @Test public void suspendedResultCanArriveBeforeLookupReturns() throws Exception {
        Danmaku otherVideo = new Danmaku("41", "100", "其他视频");
        otherVideo.z = "901";
        api.request = callback -> {
            callback.resumeWith(new Response(List.of(new Danmaku("42", "200", "回复"), otherVideo)));
            return IntrinsicsKt.getCOROUTINE_SUSPENDED();
        };
        assertEquals(List.of("42"), new ArrayList<>(details.fetch("900", ids, () -> true).keySet()));
    }

    @Test public void asynchronousFailureIsUnwrappedAndTheHostJobIsCancelled() {
        IOException failure = new IOException("lookup failed");
        api.request = callback -> {
            new Thread(() -> callback.resumeWith(ResultKt.createFailure(failure))).start();
            return IntrinsicsKt.getCOROUTINE_SUSPENDED();
        };
        assertSame(failure, assertThrows(IOException.class, () -> details.fetch("900", ids, () -> true)));
        assertTrue(api.job.isCancelled());
    }

    @Test public void invalidatedAccountDiscardsCompletedAndSuspendedRequests() {
        for (boolean suspended : new boolean[]{false, true}) {
            AtomicBoolean current = new AtomicBoolean(true);
            api.request = callback -> {
                current.set(false);
                return suspended ? IntrinsicsKt.getCOROUTINE_SUSPENDED() : new Response(List.of());
            };
            assertThrows(CancellationException.class, () -> details.fetch("900", ids, current::get));
            assertTrue(api.job.isCancelled());
        }
    }

    @Test public void timeoutCancelsTheHostAndLateCallbacksCannotAffectTheNextLookup() throws Exception {
        NativeDanmakuDetails bounded = new NativeDanmakuDetails(loader, 5);
        api.request = callback -> IntrinsicsKt.getCOROUTINE_SUSPENDED();
        assertThrows(TimeoutException.class, () -> bounded.fetch("900", ids, () -> true));
        assertTrue(api.job.isCancelled());
        api.callback.resumeWith(new Response(List.of(new Danmaku("42", "200", "旧值"))));
        api.request = callback -> new Response(null);
        assertTrue(bounded.fetch("900", ids, () -> true).isEmpty());
    }

    @Test public void requestIsSkippedBeforeDispatchWhenEmptyInvalidOrCancelled() throws Exception {
        assertTrue(details.fetch("900", List.of(), () -> true).isEmpty());
        assertThrows(IllegalArgumentException.class, () -> details.fetch("900", List.of("42 41"), () -> true));
        assertThrows(CancellationException.class, () -> details.fetch("900", ids, () -> false));
        assertNull(api.job);
    }

    @Test public void businessFailuresAndConflictingItemsRejectTheLookup() {
        Response rejected = new Response(List.of());
        rejected.LIZIZ = 1;
        Response error = new Response(List.of());
        error.LIZJ = 7;
        Response ambiguous = new Response(List.of(new Danmaku("42", "100", "A"), new Danmaku("42", "200", "B")));
        for (Response response : List.of(rejected, error, ambiguous)) {
            api.request = callback -> response;
            assertThrows(IllegalStateException.class, () -> details.fetch("900", ids, () -> true));
            assertTrue(api.job.isCancelled());
        }
    }

    interface Request {
        Object execute(Continuation<Object> callback);
    }

    public static final class Api {
        public static Api LIZ;
        Request request;
        Job job;
        String aid;
        List<String> ids;
        Continuation<Object> callback;

        public Object LIZJ(String aid, Collection<String> ids, Continuation<Object> callback) {
            this.aid = aid;
            this.ids = new ArrayList<>(ids);
            this.callback = callback;
            job = (Job) callback.getContext();
            return request.execute(callback);
        }
    }

    public static class BaseResponse {
        public int LIZIZ, LIZJ;
    }

    public static final class Response extends BaseResponse {
        public List<Danmaku> LJFF;
        Response(List<Danmaku> items) { LJFF = items; }
    }

    public static final class Danmaku {
        public String v, z = "900", A, C;
        public long B = 1200;
        public int D;
        public boolean N;
        Danmaku(String id, String user, String text) {
            v = id;
            A = user;
            C = text;
        }
    }
}
