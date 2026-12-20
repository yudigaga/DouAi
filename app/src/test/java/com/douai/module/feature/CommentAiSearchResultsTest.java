package com.douai.module.feature;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public final class CommentAiSearchResultsTest {
    @Test public void observesOnlyRunResultsWithoutChangingTheToolResponse() throws Exception {
        CommentAiSearchResults collected = new CommentAiSearchResults("19");
        AtomicInteger requests = new AtomicInteger();
        AtomicInteger runs = new AtomicInteger();
        DouyinSearch.Item first = item("20", "first");
        DouyinSearch.Result response = new DouyinSearch.Result("first query", Arrays.asList(
                item("19", "current"), null, item("20x", "invalid"), item("020", "invalid"),
                first, item("20", "duplicate"), item("21", "next")));
        DouyinSearch observed = collected.observe((query, limit) -> {
            requests.incrementAndGet();
            assertEquals("first query", query);
            assertEquals(5, limit);
            return new DouyinSearch.Request() {
                @Override public DouyinSearch.Result run(long deadlineNanos) {
                    runs.incrementAndGet();
                    assertEquals(123L, deadlineNanos);
                    return response;
                }

                @Override public void cancel() { }
            };
        });
        assertEquals(0, requests.get());
        DouyinSearch.Request prepared = observed.prepare("first query", 5);
        assertEquals(1, requests.get());
        assertEquals(0, runs.get());
        assertTrue(collected.snapshot().isEmpty());
        assertSame(response, prepared.run(123L));
        assertEquals(1, runs.get());
        assertEquals(List.of("20", "21"), ids(collected.snapshot()));
        assertSame(first, collected.snapshot().get(0));
    }

    @Test public void keepsFiveDistinctItemsAcrossExplicitPagesAndPreservesPreviousSnapshots() throws Exception {
        CommentAiSearchResults collected = new CommentAiSearchResults("19");
        DouyinSearch observed = collected.observe(new DouyinSearch() {
            @Override public Request prepare(String query, int limit) {
                return complete(query, item("21", "first"), item("22", "second"));
            }

            @Override public Request preparePage(String query, int limit, long offset, String searchId) {
                assertEquals("second query", query);
                assertEquals(3, limit);
                assertEquals(2L, offset);
                assertEquals("request", searchId);
                return complete(query, item("21", "repeated"), item("23", "third"),
                        item("24", "fourth"), item("25", "fifth"), item("26", "sixth"));
            }
        });
        observed.prepare("first query", 5).run(123L);
        List<DouyinSearch.Item> earlier = collected.snapshot();
        observed.preparePage("second query", 3, 2L, "request").run(456L);
        List<DouyinSearch.Item> latest = collected.snapshot();
        assertEquals(List.of("21", "22"), ids(earlier));
        assertEquals(List.of("21", "22", "23", "24", "25"), ids(latest));
        assertEquals("first", latest.get(0).title);
        assertThrows(UnsupportedOperationException.class, () -> latest.add(item("27", "not allowed")));
    }

    @Test public void preservesAbsentSearchAndDoesNotCollectCancelledResults() throws Exception {
        CommentAiSearchResults collected = new CommentAiSearchResults("19");
        assertNull(collected.observe(null));
        assertNull(collected.observe((query, limit) -> null).prepare("unavailable", 5));
        AtomicReference<DouyinSearch.Request> observedRequest = new AtomicReference<>();
        AtomicInteger cancellations = new AtomicInteger();
        DouyinSearch.Result returnedLate = new DouyinSearch.Result("cancel", List.of(item("20", "late")));
        DouyinSearch search = collected.observe((query, limit) -> new DouyinSearch.Request() {
            @Override public DouyinSearch.Result run(long deadlineNanos) {
                observedRequest.get().cancel();
                return returnedLate;
            }

            @Override public void cancel() { cancellations.incrementAndGet(); }
        });
        observedRequest.set(search.prepare("cancel", 5));
        assertSame(returnedLate, observedRequest.get().run(123L));
        assertEquals(1, cancellations.get());
        assertTrue(collected.snapshot().isEmpty());
    }

    private static DouyinSearch.Request complete(String query, DouyinSearch.Item... items) {
        DouyinSearch.Result result = new DouyinSearch.Result(query, Arrays.asList(items));
        return new DouyinSearch.Request() {
            @Override public DouyinSearch.Result run(long deadlineNanos) { return result; }
            @Override public void cancel() { }
        };
    }

    private static DouyinSearch.Item item(String aid, String title) {
        return new DouyinSearch.Item(aid, title, "", "", "");
    }

    private static List<String> ids(List<DouyinSearch.Item> items) {
        return items.stream().map(item -> item.awemeId).collect(Collectors.toList());
    }
}
