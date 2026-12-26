package com.douai.module.ai.skills;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import com.douai.module.ai.skills.SkillHttpsTransport.Admission;
import com.douai.module.ai.skills.SkillHttpsTransport.Failure;
import com.douai.module.ai.skills.SkillHttpsTransport.Format;
import com.douai.module.ai.skills.SkillHttpsTransport.Kind;
import com.douai.module.ai.skills.SkillHttpsTransport.Method;
import com.douai.module.ai.skills.SkillHttpsTransport.Response;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.Test;

public class SkillNetworkTest {
    private static final String TOKEN = "synthetic-token";
    private static final byte CHECK = 1;
    private static final byte RESULT = 3;

    @Test public void moduleRejectsPrivateTargetsInvalidFormatsAndOversizedBodiesBeforeAdmission() throws IOException {
        reject("https://127.0.0.1/api", false, 2, Kind.ADDRESS);
        reject("https://198.18.1.2/api", false, 2, Kind.ADDRESS);
        reject("https://example.test/api", true, 2, Kind.REQUEST);
        reject("https://example.test/api", false, SkillHttpsTransport.MAX_REQUEST_BYTES + 1, Kind.REQUEST);
    }

    private static void reject(String endpoint, boolean imageBearer, int length, Kind expected) throws IOException {
        ByteArrayOutputStream request = new ByteArrayOutputStream();
        assertThrows(Failure.class, () -> SkillNetwork.exchange(input(new byte[0]), new DataOutputStream(request),
                Method.POST, Format.JSON, imageBearer, endpoint, TOKEN, new byte[length], deadline(), 100, () -> {}));
        ByteArrayOutputStream response = new ByteArrayOutputStream();
        SkillNetwork.serve(input(request.toByteArray()), new DataOutputStream(response));
        Failure failure = assertThrows(Failure.class, () -> read(response.toByteArray(), () -> {}));
        assertEquals(expected, failure.kind());
        assertFalse(failure.mayHaveSent());
    }

    @Test public void closedChannelIsAmbiguousOnlyAfterHostApproval() {
        Failure before = assertThrows(Failure.class, () -> read(new byte[0], () -> {}));
        assertEquals(Kind.TRANSPORT, before.kind());
        assertFalse(before.mayHaveSent());
        Failure after = assertThrows(Failure.class, () -> read(new byte[]{CHECK}, () -> {}));
        assertEquals(Kind.TRANSPORT, after.kind());
        assertTrue(after.mayHaveSent());
    }

    @Test public void staleGrantDoesNotReleaseTheRequestOrExposeTheReason() {
        Failure refused = assertThrows(Failure.class,
                () -> read(new byte[]{CHECK}, () -> { throw new IOException(TOKEN); }));
        assertEquals(Kind.ADMISSION, refused.kind());
        assertFalse(refused.mayHaveSent());
        assertFalse(refused.getMessage().contains(TOKEN));
        assertNull(refused.getCause());
    }

    @Test public void cancellingWhileWaitingForTheGrantCannotReleaseTheRequest() throws Exception {
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch unblock = new CountDownLatch(1);
        AtomicReference<Failure> result = new AtomicReference<>();
        Thread host = new Thread(() -> {
            try {
                read(new byte[]{CHECK}, () -> {
                    entered.countDown();
                    try { unblock.await(5, TimeUnit.SECONDS); }
                    catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); }
                });
            } catch (Failure failure) {
                result.set(failure);
            }
        });
        host.start();
        try {
            assertTrue(entered.await(3, TimeUnit.SECONDS));
            host.interrupt();
            host.join(2_000);
            assertFalse(host.isAlive());
            assertEquals(Kind.CANCELLED, result.get().kind());
            assertFalse(result.get().mayHaveSent());
        } finally {
            unblock.countDown();
        }
    }

    @Test public void responseCrossesTheStreamWithTheOriginalByteLimit() throws IOException {
        byte[] bytes = new byte[2 * 1024 * 1024];
        bytes[bytes.length - 1] = 7;
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(buffer);
        out.writeByte(CHECK);
        out.writeByte(RESULT);
        out.writeInt(200);
        out.writeUTF("video/mp4");
        out.writeInt(bytes.length);
        out.write(bytes);
        assertArrayEquals(bytes, read(buffer.toByteArray(), () -> {}).body());
        Failure overflow = assertThrows(Failure.class, () -> SkillNetwork.exchange(input(buffer.toByteArray()),
                new DataOutputStream(new ByteArrayOutputStream()), Method.GET, Format.MP4, false,
                "https://example.test/api", TOKEN, null, deadline(), bytes.length - 1, () -> {}));
        assertEquals(Kind.RESPONSE_LIMIT, overflow.kind());
        assertTrue(overflow.mayHaveSent());
    }

    private static Response read(byte[] reply, Admission admission) throws Failure {
        return SkillNetwork.exchange(input(reply), new DataOutputStream(new ByteArrayOutputStream()),
                Method.GET, Format.MP4, false, "https://example.test/api", TOKEN, null, deadline(),
                SkillHttpsTransport.MAX_VIDEO_BYTES, admission);
    }

    private static DataInputStream input(byte[] bytes) {
        return new DataInputStream(new ByteArrayInputStream(bytes));
    }

    private static long deadline() { return System.nanoTime() + TimeUnit.SECONDS.toNanos(8); }
}
