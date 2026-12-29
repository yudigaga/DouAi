package com.douai.module.feature;

import com.douai.module.feature.NativeDanmakuDetails.Item;
import com.douai.module.scan.HostAdaptation;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CancellationException;

import static com.douai.module.feature.NativeCommentReplyInboxTest.*;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = 35)
public class NativeDanmakuInboxTest {
    private final Api api = new Api();
    private final Map<String, Item> details = new HashMap<>();
    private final List<Set<String>> batches = new ArrayList<>();
    private NativeCommentReplyInbox inbox;
    private HostAdaptation.Profile previous;
    private boolean switchAccount;

    @Before public void setUp() throws Exception {
        previous = HostAdaptation.currentProfile();
        HostAdaptation.setCurrentProfile(HostAdaptation.PROFILE_417);
        Provider.b = api;
        api.expectedGroup = 520;
        AccountFactory.service = new Account();
        AccountFactory.service.user = new User("100");
        inbox = new NativeCommentReplyInbox(report(), getClass().getClassLoader(), null, null, (aid, ids, valid) -> {
            assertEquals("900", aid);
            batches.add(Set.copyOf(ids));
            if (switchAccount) AccountFactory.service.user = new User("123");
            return details;
        });
        details.put("11", new Item("11", "900", "100", "我的原弹幕", 1400, 0, false));
        details.put("12", new Item("12", "900", "200", "收到的回复", 4600, 1, false));
    }

    @After public void close() {
        if (inbox != null) inbox.close();
        HostAdaptation.setCurrentProfile(previous);
    }

    private Notice notice() {
        Notice notice = new Notice();
        notice.nid = "80";
        notice.createTime = 501;
        notice.awemeId = "900";
        NestedNotice payload = new NestedNotice();
        payload.g = List.of(new User("200"));
        payload.aweme = new Work();
        payload.aweme.aid = "900";
        payload.G = new DanmakuInfo();
        payload.G.a = "12";
        payload.r = "aweme://aweme/detail/900?danmaku_id=12&parent_danmaku_id=11";
        notice.interactiveGeneralNoticeStruct = payload;
        return notice;
    }

    private List<CommentReplyEvent> scan(Notice... notices) throws Exception {
        api.pages.add(page(false, 0, 0, notices));
        return inbox.scan(100, 500, () -> true);
    }

    @Test public void firstScanUsesReceivedGroupAndNeverMarksReadOrFetchesContent() throws Exception {
        api.pages.add(page(false, 0, 0, notice()));
        assertEquals(501, inbox.baseline(100, () -> true));
        assertEquals(List.of("12"), inbox.baselineCommentIds());
        assertEquals(520, api.calls.get(0)[3]);
        assertEquals(0, api.calls.get(0)[5]);
        assertTrue(batches.isEmpty());
    }

    @Test public void oneVerifiedConversationKeepsIncomingOffsetAndTargetsTheReply() throws Exception {
        Notice first = notice();
        api.pages.add(page(true, 901, 501, first));
        List<CommentReplyEvent> replies = scan(notice());
        assertEquals(1, replies.size());
        assertEquals(List.of(Set.of("11", "12")), batches);
        assertEquals(901L, api.calls.get(1)[0]);
        assertEquals(501L, api.calls.get(1)[1]);
        CommentReplyEvent event = replies.get(0);
        assertSame(first.interactiveGeneralNoticeStruct.aweme, event.work);
        assertEquals("11", event.parentId);
        assertEquals("12", event.incomingId);
        assertEquals("200", event.senderUid);
        assertEquals("我的原弹幕", event.originalText);
        assertEquals("收到的回复", event.text);
        assertEquals(4600, event.danmaku.offsetMillis());
        assertFalse(event.danmaku.author());
    }

    @Test public void unrelatedLikesAndConflictingRoutesDoNotEnterTheLookup() throws Exception {
        Notice digg = notice(), deleted = notice(), disabled = notice(), own = notice(), old = notice();
        Notice foreign = notice(), plain = notice(), conflict = notice(), duplicate = notice();
        digg.diggNotice = new Object();
        deleted.interactiveGeneralNoticeStruct.B = 1;
        disabled.itemDisable = true;
        own.interactiveGeneralNoticeStruct.g = List.of(new User("100"));
        old.createTime = 499;
        foreign.awemeId = "901";
        plain.interactiveGeneralNoticeStruct.r = "aweme://aweme/detail/900?danmaku_id=12";
        conflict.interactiveGeneralNoticeStruct.t = "aweme://aweme/detail/900?danmaku_id=12&parent_danmaku_id=99";
        duplicate.interactiveGeneralNoticeStruct.r += "&parent_danmaku_id=11";
        assertTrue(scan(digg, deleted, disabled, own, old, foreign, plain, conflict, duplicate).isEmpty());
        Notice otherParent = notice();
        otherParent.interactiveGeneralNoticeStruct.r = conflict.interactiveGeneralNoticeStruct.t;
        assertTrue(scan(notice(), otherParent, notice()).isEmpty());
        assertTrue(batches.isEmpty());
    }

    @Test public void detailChecksRejectCrossAccountCrossWorkDeletedOrAdvertisedMessages() throws Exception {
        Item original = details.remove("11");
        assertTrue(scan(notice()).isEmpty());
        details.put("11", new Item("11", "900", "101", "其他人的弹幕", 100, 1, false));
        assertTrue(scan(notice()).isEmpty());
        details.put("11", original);
        for (Item invalid : List.of(new Item("12", "901", "200", "其他作品", 100, 1, false),
                new Item("12", "900", "201", "其他用户", 100, 1, false),
                new Item("12", "900", "200", "广告", 100, 1, true),
                new Item("12", "900", "200", "已删除", 100, 2, false),
                new Item("12", "900", "200", "", 100, 1, false))) {
            details.put("12", invalid);
            assertTrue(scan(notice()).isEmpty());
        }
    }

    @Test public void changeOfAccountDuringDetailReadCancelsTheWholePage() {
        switchAccount = true;
        assertThrows(CancellationException.class, () -> scan(notice()));
        assertEquals(0, inbox.scannedThrough());
    }
}
