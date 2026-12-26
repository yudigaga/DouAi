package com.douai.module.feature;

/** A verified incoming reply and its captured host publish target. */
final class CommentReplyEvent {
    final String noticeId, aid, incomingId, rootId, parentId, senderUid, senderName, text, originalText;
    final long createdAt;
    final Object work, targetComment;
    final boolean nativeWorkBound;

    CommentReplyEvent(String noticeId, String aid, String incomingId, String rootId,
                      String senderUid, String senderName, String text, String originalText,
                      long createdAt, Object work, Object targetComment) {
        this(noticeId, aid, incomingId, rootId, senderUid, senderName, text, originalText,
                createdAt, work, targetComment, false);
    }

    CommentReplyEvent(String noticeId, String aid, String incomingId, String rootId,
                      String senderUid, String senderName, String text, String originalText,
                      long createdAt, Object work, Object targetComment, boolean nativeWorkBound) {
        this(noticeId, aid, incomingId, rootId, senderUid, senderName, text, originalText,
                createdAt, work, targetComment, nativeWorkBound, rootId);
    }

    CommentReplyEvent(String noticeId, String aid, String incomingId, String rootId,
                      String senderUid, String senderName, String text, String originalText,
                      long createdAt, Object work, Object targetComment, boolean nativeWorkBound, String parentId) {
        this.noticeId = noticeId;
        this.aid = aid;
        this.incomingId = incomingId;
        this.rootId = rootId;
        this.parentId = parentId;
        this.senderUid = senderUid;
        this.senderName = senderName;
        this.text = text;
        this.originalText = originalText;
        this.createdAt = createdAt;
        this.work = work;
        this.targetComment = targetComment;
        this.nativeWorkBound = nativeWorkBound;
    }
}
