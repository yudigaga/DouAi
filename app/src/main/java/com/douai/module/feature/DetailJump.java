package com.douai.module.feature;

import java.util.function.BooleanSupplier;

/** A single request to position a newly opened detail. Only the readback may repeat. */
final class DetailJump {
    enum Step { WAIT, MOVE, REACHED, UNCONFIRMED }

    final String account, aid;
    final long millis, loopEnd, accountEpoch, deadline;
    final PhotoPageAccess.Page photo;
    private final BooleanSupplier current;
    private long verifyUntil;
    private Object source;

    DetailJump(String account, long accountEpoch, String aid, long millis, PhotoPageAccess.Page photo,
               BooleanSupplier current, long now) {
        this(account, accountEpoch, aid, millis, -1, photo, current, now);
    }

    DetailJump(String account, long accountEpoch, String aid, long millis, long loopEnd, PhotoPageAccess.Page photo,
               BooleanSupplier current, long now) {
        this.account = account;
        this.accountEpoch = accountEpoch;
        this.aid = aid;
        this.millis = millis;
        this.loopEnd = loopEnd;
        this.photo = photo;
        this.current = current;
        deadline = now + BookmarkJump.TTL;
    }

    boolean current(String uid, long epoch) {
        return account.equals(uid) && accountEpoch == epoch && current.getAsBoolean();
    }

    boolean expired(long now) {
        return now >= deadline || source != null && now >= verifyUntil;
    }

    boolean sameRoute(String uid, long epoch, String target, long now) {
        return source == null && !expired(now) && account.equals(uid) && accountEpoch == epoch && aid.equals(target);
    }

    Step picture(Object holder, PhotoPageAccess.Page actual, long now) {
        if (expired(now) || photo.identity().isEmpty() || source != null && source != holder)
            return Step.UNCONFIRMED;
        if (actual != null) {
            if (actual.count() != photo.count() || !photo.identity().equals(actual.identity())) return Step.UNCONFIRMED;
            if (actual.index() == photo.index()) return Step.REACHED;
            if (source == null) {
                if (actual.index() != 0) return Step.UNCONFIRMED;
                source = holder;
                verifyUntil = now + 1_200;
                return Step.MOVE;
            }
        }
        return Step.WAIT;
    }

    Step video(PlaybackPositionAccess.Snapshot actual, long now) {
        if (expired(now) || millis < 0) return Step.UNCONFIRMED;
        if (actual != null) {
            if (!aid.equals(actual.aid) || millis >= actual.duration) return Step.UNCONFIRMED;
            if (loopEnd != -1 && (loopEnd > actual.duration || loopEnd < millis || loopEnd - millis < 1000))
                return Step.UNCONFIRMED;
            if (source == null) {
                source = actual.player;
                verifyUntil = now + 1_200;
                return Step.MOVE;
            }
            if (source != actual.player) return Step.UNCONFIRMED;
            if (Math.abs(actual.millis - millis) <= 2_000) return Step.REACHED;
        }
        return Step.WAIT;
    }
}
