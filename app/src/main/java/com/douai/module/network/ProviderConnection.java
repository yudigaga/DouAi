package com.douai.module.network;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Map;
import java.util.TreeMap;

/** Adapter for the fixed-length requests issued by DouAi's provider clients. */
final class ProviderConnection extends HttpURLConnection {
    interface Pipe {
        void connect(int timeoutMs) throws IOException;
        DataInputStream input();
        DataOutputStream output();
        void close();
    }

    private final Pipe pipe;
    private final Map<String, String> request = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
    private final Map<String, String> headers = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
    private volatile boolean closed;
    private OutputStream upload;
    private InputStream body;

    ProviderConnection(URL url, Pipe pipe) {
        super(url);
        this.pipe = pipe;
        setInstanceFollowRedirects(false);
    }

    @Override public void setRequestProperty(String name, String value) {
        if (connected) throw new IllegalStateException();
        request.put(name, value);
    }

    @Override public void connect() throws IOException {
        if (closed) throw new InterruptedIOException();
        if (connected) return;
        long size = fixedContentLengthLong >= 0 ? fixedContentLengthLong : fixedContentLength;
        if (doOutput && size < 0) throw new IOException("请求缺少正文长度");
        int connectMs = getConnectTimeout() > 0 ? getConnectTimeout() : 15000;
        pipe.connect(connectMs);
        connected = true;
        DataOutputStream out = pipe.output();
        out.writeUTF(url.toExternalForm());
        out.writeUTF(getRequestMethod());
        out.writeInt(connectMs);
        out.writeInt(getReadTimeout() > 0 ? getReadTimeout() : 30000);
        out.writeInt(request.size());
        for (Map.Entry<String, String> entry : request.entrySet()) {
            out.writeUTF(entry.getKey());
            out.writeUTF(entry.getValue());
        }
        out.writeLong(doOutput ? size : -1);
        out.flush();
        if (doOutput) upload = new OutputStream() {
            private long remaining = size;

            @Override public void write(int value) throws IOException {
                if (remaining == 0) throw new IOException("请求超过指定长度");
                out.write(value);
                remaining--;
            }

            @Override public void write(byte[] bytes, int offset, int length) throws IOException {
                if (length > remaining) throw new IOException("请求超过指定长度");
                out.write(bytes, offset, length);
                remaining -= length;
            }

            @Override public void close() throws IOException {
                if (remaining != 0) throw new IOException("请求正文不完整");
                out.flush();
            }
        };
    }

    @Override public OutputStream getOutputStream() throws IOException {
        connect();
        if (upload == null) throw new IOException("请求未启用正文");
        return upload;
    }

    @Override public int getResponseCode() throws IOException {
        if (responseCode != -1) return responseCode;
        connect();
        if (upload != null) upload.close();
        DataInputStream in = pipe.input();
        int status = ProviderHttp.readCode(in);
        if (status < 100 || status > 599) throw new IOException("网络服务响应无效");
        for (String key : ProviderHttp.RESPONSE_HEADERS) {
            String value = in.readUTF();
            if (!value.isEmpty()) headers.put(key, value);
        }
        body = new InputStream() {
            private int remaining;
            private boolean done;
            private final byte[] single = new byte[1];

            @Override public int read() throws IOException {
                return read(single, 0, 1) == -1 ? -1 : single[0] & 255;
            }

            @Override public int read(byte[] bytes, int offset, int length) throws IOException {
                if (length == 0) return 0;
                if (done) return -1;
                if (remaining == 0) {
                    remaining = ProviderHttp.readCode(in);
                    if (remaining == 0) {
                        done = true;
                        return -1;
                    }
                }
                int count = in.read(bytes, offset, Math.min(length, remaining));
                if (count < 0) throw new IOException("网络服务响应中断");
                remaining -= count;
                return count;
            }

            @Override public void close() { disconnect(); }
        };
        return responseCode = status;
    }

    @Override public String getHeaderField(String name) { return name == null ? null : headers.get(name); }
    @Override public String getContentType() { return headers.get("Content-Type"); }
    @Override public long getContentLengthLong() { return getHeaderFieldLong("Content-Length", -1); }
    @Override public InputStream getErrorStream() { return responseCode >= 400 ? body : null; }

    @Override public InputStream getInputStream() throws IOException {
        getResponseCode();
        return body;
    }

    @Override public boolean usingProxy() { return false; }

    @Override public void disconnect() {
        if (!closed) {
            closed = true;
            pipe.close();
        }
    }
}
