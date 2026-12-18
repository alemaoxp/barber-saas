package com.barbersaas.push.service;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.apache.http.HttpResponse;
import org.apache.http.client.methods.HttpPost;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.net.SocketTimeoutException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PushHttpTransportTest {

    private HttpServer server;
    private ExecutorService serverExecutor;
    private ServerSocket slowServer;
    private ExecutorService slowServerExecutor;

    @AfterEach
    void stopServer() {
        if (server != null) server.stop(0);
        if (serverExecutor != null) serverExecutor.shutdownNow();
        if (slowServer != null) {
            try {
                slowServer.close();
            } catch (IOException ignored) {
                // The test server is already stopped.
            }
        }
        if (slowServerExecutor != null) slowServerExecutor.shutdownNow();
    }

    @Test
    void fastProviderResponseCompletesNormally() throws Exception {
        startServer("/fast", exchange -> respond(exchange, 201));

        HttpResponse response = transport(Duration.ofSeconds(2), 1_000, 1_000)
                .send(new HttpPost(uri("/fast")));

        assertEquals(201, response.getStatusLine().getStatusCode());
    }

    @Test
    void slowProviderIsTimedOutAndItsConnectionIsClosed() throws Exception {
        CountDownLatch requestReceived = new CountDownLatch(1);
        CountDownLatch clientDisconnected = new CountDownLatch(1);
        URI endpoint = startSilentServer(requestReceived, clientDisconnected);

        long startedAt = System.nanoTime();
        assertThrows(PushDeliveryTimeoutException.class,
                () -> transport(Duration.ofMillis(200), 500, 2_000)
                        .send(new HttpPost(endpoint)));
        long elapsedMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt);

        assertTrue(requestReceived.await(1, TimeUnit.SECONDS));
        assertTrue(elapsedMillis < 1_500, "timeout must include cancellation and HTTP client close");
        assertTrue(clientDisconnected.await(2, TimeUnit.SECONDS),
                "cancelling the Future must close the pending local HTTP connection");
    }

    @Test
    void immediateProviderFailureIsReturnedWithoutRetry() throws Exception {
        startServer("/unavailable", exchange -> respond(exchange, 503));

        HttpResponse response = transport(Duration.ofSeconds(2), 1_000, 1_000)
                .send(new HttpPost(uri("/unavailable")));

        assertEquals(503, response.getStatusLine().getStatusCode());
    }

    @Test
    void responseInactivityLimitFailsBeforeTheTotalAttemptDeadline() throws Exception {
        CountDownLatch requestReceived = new CountDownLatch(1);
        startServer("/delayed-response", exchange -> {
            requestReceived.countDown();
            try {
                Thread.sleep(1_000);
                respond(exchange, 201);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
            } finally {
                exchange.close();
            }
        });

        long startedAt = System.nanoTime();
        ExecutionException failure = assertThrows(ExecutionException.class,
                () -> transport(Duration.ofSeconds(3), 500, 150)
                        .send(new HttpPost(uri("/delayed-response"))));
        long elapsedMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt);

        assertTrue(requestReceived.await(1, TimeUnit.SECONDS));
        assertTrue(hasCause(failure, SocketTimeoutException.class),
                "the configured response inactivity timeout should fail the HTTP operation");
        assertTrue(elapsedMillis < 1_500, "socket response timeout should bound an idle provider");
    }

    private static boolean hasCause(Throwable throwable, Class<? extends Throwable> type) {
        for (Throwable cause = throwable; cause != null; cause = cause.getCause()) {
            if (type.isInstance(cause)) return true;
        }
        return false;
    }

    private PushHttpTransport transport(Duration totalTimeout, int connectTimeout, int responseTimeout) {
        return new PushHttpTransport(totalTimeout.toMillis(), connectTimeout, responseTimeout, 250);
    }

    private void startServer(String path, com.sun.net.httpserver.HttpHandler handler) throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        serverExecutor = Executors.newCachedThreadPool();
        server.setExecutor(serverExecutor);
        server.createContext(path, handler);
        server.start();
    }

    private URI startSilentServer(CountDownLatch requestReceived, CountDownLatch clientDisconnected)
            throws IOException {
        slowServer = new ServerSocket(0, 0, InetAddress.getLoopbackAddress());
        slowServerExecutor = Executors.newSingleThreadExecutor();
        slowServerExecutor.submit(() -> {
            try (Socket socket = slowServer.accept()) {
                socket.setSoTimeout(3_000);
                BufferedReader reader = new BufferedReader(new InputStreamReader(
                        socket.getInputStream(), StandardCharsets.US_ASCII));
                String line;
                while ((line = reader.readLine()) != null && !line.isEmpty()) {
                    // Read the request headers before observing the idle connection.
                }
                requestReceived.countDown();
                if (socket.getInputStream().read() == -1) clientDisconnected.countDown();
            } catch (IOException ignored) {
                // A reset also proves that cancellation closed the pending connection.
                clientDisconnected.countDown();
            }
        });
        return URI.create("http://127.0.0.1:" + slowServer.getLocalPort() + "/slow");
    }

    private URI uri(String path) {
        return URI.create("http://127.0.0.1:" + server.getAddress().getPort() + path);
    }

    private static void respond(HttpExchange exchange, int status) throws IOException {
        byte[] body = "ok".getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(status, body.length);
        exchange.getResponseBody().write(body);
        exchange.close();
    }
}
