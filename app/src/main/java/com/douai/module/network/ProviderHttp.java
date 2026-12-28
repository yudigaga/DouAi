package com.douai.module.network;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.util.concurrent.TimeUnit;

import javax.net.ssl.SSLException;

import okhttp3.Call;
import okhttp3.HttpUrl;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okio.BufferedSink;

/** Runs in the module. A zero-length frame, never a broken IPC stream, marks a complete response. */
final class ProviderHttp {
    static final int MAX_REPORT_SECONDS = 600;
    static final String[] RESPONSE_HEADERS = {"Content-Type", "Content-Length", "Retry-After", "MCP-Session-Id"};
    private static final OkHttpClient CLIENT = new OkHttpClient.Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .retryOnConnectionFailure(false)
            .build();
    private volatile Call call;
    private volatile boolean cancelled;
    private final int maxReadMillis;

    ProviderHttp(boolean report) {
        maxReadMillis = report ? MAX_REPORT_SECONDS * 1000 : 120_000;
    }

    void cancel() {
        cancelled = true;
        Call active = call;
        if (active != null) active.cancel();
    }

    void serve(DataInputStream in, DataOutputStream out) throws IOException {
        try {
            execute(in, out);
        } catch (IOException | IllegalArgumentException failure) {
            // Do not send exception text across IPC: it can contain URLs, payloads or credentials.
            out.writeInt(failure instanceof SocketTimeoutException ? -1
                    : failure instanceof UnknownHostException ? -2
                    : failure instanceof SSLException ? -3
                    : failure instanceof ConnectException ? -4 : -5);
        }
        out.flush();
    }

    static int readCode(DataInputStream input) throws IOException {
        int code = input.readInt();
        if (code >= 0) return code;
        throw switch (code) {
            case -1 -> new SocketTimeoutException();
            case -2 -> new UnknownHostException();
            case -3 -> new SSLException("TLS 连接失败");
            case -4 -> new ConnectException();
            default -> new IOException("DouAi 网络请求失败");
        };
    }

    private void execute(DataInputStream in, DataOutputStream out) throws IOException {
        HttpUrl url = HttpUrl.get(in.readUTF());
        String method = in.readUTF();
        int connect = in.readInt();
        int read = in.readInt();
        int count = in.readInt();
        if (!url.username().isEmpty() || !url.password().isEmpty()
                || !(method.equals("GET") || method.equals("POST") || method.equals("DELETE"))
                || connect <= 0 || connect > 120000 || read <= 0 || read > maxReadMillis
                || count < 0 || count > 128) throw new IOException();
        Request.Builder request = new Request.Builder().url(url);
        for (int i = 0; i < count; i++) {
            request.header(in.readUTF(), in.readUTF());
        }
        long length = in.readLong();
        if (length < -1 || method.equals("GET") && length >= 0) throw new IOException();
        request.method(method, length < 0 ? null : upload(in, length));
        call = CLIENT.newBuilder()
                .connectTimeout(connect, TimeUnit.MILLISECONDS)
                .writeTimeout(Math.min(read, 120_000), TimeUnit.MILLISECONDS)
                .readTimeout(read, TimeUnit.MILLISECONDS)
                .build().newCall(request.build());
        if (cancelled) throw new IOException();
        try (Response response = call.execute()) {
            out.writeInt(response.code());
            for (String key : RESPONSE_HEADERS) out.writeUTF(response.header(key, ""));
            out.flush();
            if (response.body() != null) {
                InputStream body = response.body().byteStream();
                byte[] buffer = new byte[16384];
                int size;
                while ((size = body.read(buffer)) != -1) {
                    if (size == 0) continue;
                    out.writeInt(size);
                    out.write(buffer, 0, size);
                    out.flush();
                }
            }
            out.writeInt(0);
        }
    }

    private static RequestBody upload(DataInputStream in, long length) {
        return new RequestBody() {
            @Override public MediaType contentType() { return null; }
            @Override public boolean isOneShot() { return true; }
            @Override public long contentLength() { return length; }
            @Override public void writeTo(BufferedSink sink) throws IOException {
                byte[] buffer = new byte[16384];
                long remaining = length;
                while (remaining > 0) {
                    int count = in.read(buffer, 0, (int) Math.min(remaining, buffer.length));
                    if (count == -1) throw new IOException();
                    sink.write(buffer, 0, count);
                    remaining -= count;
                }
            }
        };
    }
}
