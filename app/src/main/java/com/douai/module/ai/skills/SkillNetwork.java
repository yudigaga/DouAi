package com.douai.module.ai.skills;

import com.douai.module.ai.skills.SkillHttpsTransport.Admission;
import com.douai.module.ai.skills.SkillHttpsTransport.Failure;
import com.douai.module.ai.skills.SkillHttpsTransport.Format;
import com.douai.module.ai.skills.SkillHttpsTransport.Kind;
import com.douai.module.ai.skills.SkillHttpsTransport.Method;
import com.douai.module.ai.skills.SkillHttpsTransport.Response;
import com.douai.module.network.ProviderNetwork;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.util.function.Predicate;

import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.X509TrustManager;

import okhttp3.Dns;

/** The module verifies the TLS peer. Only the host can recheck the current skill grant. */
public final class SkillNetwork {
    private static final int CHECK = 1;
    private static final int ALLOW = 2;
    private static final int RESULT = 3;
    private static final int FAILED = 4;

    private SkillNetwork() {}

    static Response request(Method method, Format format, boolean imageBearer, String endpoint,
                            String bearer, byte[] body, long deadline, int limit, Admission admission) throws Failure {
        boolean completed = false;
        try (ProviderNetwork.Channel channel = ProviderNetwork.openSkill(deadline)) {
            Response response = exchange(channel.input(), channel.output(), method, format, imageBearer,
                    endpoint, bearer, body, deadline, limit, admission);
            completed = true;
            return response;
        } catch (Failure failure) {
            throw failure;
        } catch (IOException | RuntimeException unavailable) {
            throw interruptedOrTransport(deadline, completed);
        }
    }

    static Response exchange(DataInputStream input, DataOutputStream output, Method method, Format format,
                             boolean imageBearer, String endpoint, String bearer, byte[] body, long deadline,
                             int limit, Admission admission) throws Failure {
        boolean granted = false;
        try {
            output.writeUTF(method.name());
            output.writeUTF(format.name());
            output.writeBoolean(imageBearer);
            output.writeUTF(endpoint);
            output.writeUTF(bearer);
            output.writeLong(deadline);
            output.writeInt(limit);
            output.writeInt(body == null ? 0 : body.length);
            if (body != null) output.write(body);
            output.flush();

            int event = input.readUnsignedByte();
            if (event == CHECK) {
                SkillHttpsTransport.admit(deadline, admission);
                if (Thread.currentThread().isInterrupted()) throw new Failure(Kind.CANCELLED, false);
                // A broken channel after this point cannot prove the request was never sent.
                granted = true;
                output.writeByte(ALLOW);
                output.flush();
                event = input.readUnsignedByte();
            }
            if (event == FAILED) throw new Failure(Kind.valueOf(input.readUTF()), input.readBoolean());
            if (!granted || event != RESULT) throw new Failure(Kind.TRANSPORT, granted);
            int status = input.readInt();
            String type = input.readUTF();
            int length = input.readInt();
            if (length < 0 || length > limit) throw new Failure(Kind.RESPONSE_LIMIT, true);
            byte[] bytes = new byte[length];
            input.readFully(bytes);
            if (Thread.currentThread().isInterrupted() || deadline - System.nanoTime() <= 0) {
                throw interruptedOrTransport(deadline, true);
            }
            return new Response(status, type, bytes);
        } catch (Failure failure) {
            throw failure;
        } catch (IOException | RuntimeException unavailable) {
            throw interruptedOrTransport(deadline, granted);
        }
    }

    private static Failure interruptedOrTransport(long deadline, boolean mayHaveSent) {
        return new Failure(Thread.currentThread().isInterrupted() ? Kind.CANCELLED
                : deadline - System.nanoTime() <= 0 ? Kind.DEADLINE : Kind.TRANSPORT, mayHaveSent);
    }

    public static void serve(DataInputStream input, DataOutputStream output) throws IOException {
        serve(input, output, Dns.SYSTEM, SkillHttpsTransport::isPublicAddress, null, null);
    }

    static void serve(DataInputStream input, DataOutputStream output, Dns resolver, Predicate<InetAddress> policy,
                      SSLSocketFactory fixtureTls, X509TrustManager fixtureTrust) throws IOException {
        Response response;
        try {
            Method method = Method.valueOf(input.readUTF());
            Format format = Format.valueOf(input.readUTF());
            boolean imageBearer = input.readBoolean();
            String endpoint = input.readUTF();
            String bearer = input.readUTF();
            long deadline = input.readLong();
            int limit = input.readInt();
            int length = input.readInt();
            if (length < 0 || length > SkillHttpsTransport.MAX_REQUEST_BYTES) throw new Failure(Kind.REQUEST, false);
            byte[] body = length == 0 ? null : new byte[length];
            if (body != null) input.readFully(body);
            response = SkillHttpsTransport.exchange(method, format, imageBearer, endpoint, bearer, body,
                    deadline, limit, () -> {
                        output.writeByte(CHECK);
                        output.flush();
                        if (input.readUnsignedByte() != ALLOW) throw new Failure(Kind.ADMISSION, false);
                    }, resolver, policy, fixtureTls, fixtureTrust);
        } catch (Failure failure) {
            output.writeByte(FAILED);
            output.writeUTF(failure.kind().name());
            output.writeBoolean(failure.mayHaveSent());
            output.flush();
            return;
        } catch (IllegalArgumentException invalid) {
            throw new IOException("Invalid skill request");
        }
        output.writeByte(RESULT);
        output.writeInt(response.status());
        output.writeUTF(response.contentType());
        output.writeInt(response.body().length);
        output.write(response.body());
        output.flush();
    }
}
