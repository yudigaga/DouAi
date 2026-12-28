package com.douai.module.network;

import org.junit.Test;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.Random;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import okhttp3.mockwebserver.SocketPolicy;
import okio.Buffer;

import static org.junit.Assert.*;

public final class ProviderConnectionTest {
    @Test public void largePostAndAudioResponsePreserveBytesAndHeaders() throws Exception {
        byte[] upload = new byte[1024 * 1024 + 251];
        byte[] audio = new byte[2 * 1024 * 1024 + 7];
        Random random = new Random(345);
        random.nextBytes(upload);
        random.nextBytes(audio);
        try (MockWebServer server = new MockWebServer(); Loopback pipe = new Loopback()) {
            server.enqueue(new MockResponse().setResponseCode(201).setHeader("Content-Type", "audio/mpeg")
                    .setHeader("Mcp-Session-Id", "next").setBody(new Buffer().write(audio)));
            ProviderConnection connection = pipe.open(server);
            connection.setRequestMethod("POST");
            connection.setRequestProperty("Authorization", "Bearer fixture");
            connection.setRequestProperty("Content-Type", "application/msgpack");
            connection.setRequestProperty("MCP-Session-Id", "previous");
            connection.setFixedLengthStreamingMode(upload.length);
            connection.setDoOutput(true);
            try (OutputStream out = connection.getOutputStream()) { out.write(upload); }
            assertEquals(201, connection.getResponseCode());
            assertNull(connection.getErrorStream());
            try (InputStream input = connection.getInputStream()) {
                assertArrayEquals(audio, input.readAllBytes());
                assertEquals(-1, input.read());
            }
            assertEquals("audio/mpeg", connection.getContentType());
            assertEquals(audio.length, connection.getContentLengthLong());
            assertEquals("next", connection.getHeaderField("mcp-session-id"));
            RecordedRequest request = server.takeRequest(2, TimeUnit.SECONDS);
            assertNotNull(request);
            assertEquals("POST", request.getMethod());
            assertEquals("/provider?lang=zh", request.getPath());
            assertEquals("Bearer fixture", request.getHeader("Authorization"));
            assertEquals("application/msgpack", request.getHeader("Content-Type"));
            assertEquals(Integer.toString(upload.length), request.getHeader("Content-Length"));
            assertEquals("previous", request.getHeader("MCP-Session-Id"));
            assertArrayEquals(upload, request.getBody().readByteArray());
            assertEquals(1, server.getRequestCount());
        }
    }

    @Test public void rateLimitRetainsRetryAfterAndChunkedErrorBody() throws Exception {
        try (MockWebServer server = new MockWebServer(); Loopback pipe = new Loopback()) {
            server.enqueue(new MockResponse().setResponseCode(429).setHeader("Retry-After", "12")
                    .setChunkedBody("busy", 2));
            ProviderConnection connection = pipe.open(server);
            assertEquals(429, connection.getResponseCode());
            assertEquals("12", connection.getHeaderField("retry-after"));
            assertEquals(-1, connection.getContentLengthLong());
            try (InputStream input = connection.getErrorStream()) {
                assertEquals("busy", new String(input.readAllBytes(), StandardCharsets.UTF_8));
            }
            assertEquals(1, server.getRequestCount());
        }
    }

    @Test public void redirectReturnsToCallerWithoutForwardingCredentials() throws Exception {
        try (MockWebServer server = new MockWebServer(); Loopback pipe = new Loopback()) {
            server.enqueue(new MockResponse().setResponseCode(302).setHeader("Location", "/other"));
            server.enqueue(new MockResponse().setBody("redirected"));
            ProviderConnection connection = pipe.open(server);
            connection.setRequestProperty("Authorization", "Bearer fixture");
            connection.setInstanceFollowRedirects(false);
            assertEquals(302, connection.getResponseCode());
            assertEquals(1, server.getRequestCount());
        }
    }

    @Test public void firstSseEventArrivesBeforeEofAndServiceLossCannotCompleteTheStream() throws Exception {
        byte[] event = "data: hello\n\n".getBytes(StandardCharsets.UTF_8);
        try (MockWebServer server = new MockWebServer(); Loopback pipe = new Loopback()) {
            // The provider keeps the connection open with more bytes outstanding.
            server.enqueue(new MockResponse().setHeader("Content-Type", "text/event-stream")
                    .setBody(new Buffer().write(event)).setHeader("Content-Length", 4096));
            ProviderConnection connection = pipe.open(server);
            assertEquals(200, connection.getResponseCode());
            try (InputStream input = connection.getInputStream()) {
                assertArrayEquals(event, input.readNBytes(event.length));
                assertEquals(1, pipe.finished.getCount());
                pipe.serviceSocket.shutdownOutput();
                assertThrows(IOException.class, input::read);
            }
        }
    }

    @Test public void upstreamTruncationIsNotSuccessfulEndOfBody() throws Exception {
        try (MockWebServer server = new MockWebServer(); Loopback pipe = new Loopback()) {
            server.enqueue(new MockResponse().setBody("partial".repeat(4096))
                    .setSocketPolicy(SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY));
            ProviderConnection connection = pipe.open(server);
            assertEquals(200, connection.getResponseCode());
            try (InputStream input = connection.getInputStream()) {
                assertThrows(IOException.class, input::readAllBytes);
            }
        }
    }

    @Test public void disconnectCancelsBothEndsOfAStalledRequest() throws Exception {
        try (MockWebServer server = new MockWebServer(); Loopback pipe = new Loopback()) {
            server.enqueue(new MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE));
            ProviderConnection connection = pipe.open(server);
            FutureTask<Integer> pending = new FutureTask<>(connection::getResponseCode);
            runWorker(pending);
            assertNotNull(server.takeRequest(3, TimeUnit.SECONDS));
            connection.disconnect();
            ExecutionException failure = assertThrows(ExecutionException.class, () -> pending.get(3, TimeUnit.SECONDS));
            assertTrue(failure.getCause() instanceof IOException);
            assertTrue(pipe.finished.await(3, TimeUnit.SECONDS));
            assertEquals(1, server.getRequestCount());
        }
    }

    @Test public void providerTimeoutReachesCallerAsSocketTimeout() throws Exception {
        try (MockWebServer server = new MockWebServer(); Loopback pipe = new Loopback()) {
            server.enqueue(new MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE));
            ProviderConnection connection = pipe.open(server);
            connection.setReadTimeout(300);
            assertThrows(SocketTimeoutException.class, connection::getResponseCode);
            assertTrue(pipe.finished.await(2, TimeUnit.SECONDS));
            assertEquals(1, server.getRequestCount());
        }
    }

    @Test public void onlyReportSessionsAcceptTheExtendedReadWindow() throws Exception {
        try (MockWebServer server = new MockWebServer(); Loopback report = new Loopback(true);
                Loopback ordinary = new Loopback()) {
            server.enqueue(new MockResponse().setBody("ok"));
            ProviderConnection other = ordinary.open(server);
            other.setReadTimeout(600_000);
            assertThrows(IOException.class, other::getResponseCode);
            assertEquals(0, server.getRequestCount());
            ProviderConnection page = report.open(server);
            page.setConnectTimeout(120_000);
            page.setReadTimeout(600_000);
            assertEquals(200, page.getResponseCode());
            assertEquals(1, server.getRequestCount());
        }
    }

    private static void runWorker(Runnable task) {
        Thread thread = new Thread(task, "provider-wire-test");
        thread.setDaemon(true);
        thread.start();
    }

    private static final class Loopback implements ProviderConnection.Pipe, AutoCloseable {
        final ProviderHttp service;
        final CountDownLatch finished = new CountDownLatch(1);
        final Socket client;
        final Socket serviceSocket;
        final DataInputStream input;
        final DataOutputStream output;

        Loopback() throws IOException { this(false); }
        Loopback(boolean report) throws IOException {
            service = new ProviderHttp(report);
            InetAddress local = InetAddress.getLoopbackAddress();
            try (ServerSocket listener = new ServerSocket(0, 1, local)) {
                client = new Socket(local, listener.getLocalPort());
                serviceSocket = listener.accept();
            }
            client.setSoTimeout(8000);
            serviceSocket.setSoTimeout(8000);
            input = new DataInputStream(client.getInputStream());
            output = new DataOutputStream(client.getOutputStream());
        }

        ProviderConnection open(MockWebServer server) {
            return new ProviderConnection(server.url("/provider?lang=zh").url(), this);
        }

        @Override public void connect(int timeoutMs) {
            runWorker(new FutureTask<>(() -> {
                try (serviceSocket) {
                    service.serve(new DataInputStream(serviceSocket.getInputStream()),
                            new DataOutputStream(serviceSocket.getOutputStream()));
                } finally { finished.countDown(); }
                return null;
            }));
        }

        @Override public DataInputStream input() { return input; }
        @Override public DataOutputStream output() { return output; }

        @Override public void close() {
            service.cancel();
            try {
                client.close();
                serviceSocket.close();
            } catch (IOException failure) { throw new UncheckedIOException(failure); }
        }
    }
}
