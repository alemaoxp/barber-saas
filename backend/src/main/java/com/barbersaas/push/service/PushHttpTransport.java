package com.barbersaas.push.service;

import org.apache.http.HttpResponse;
import org.apache.http.client.config.RequestConfig;
import org.apache.http.client.methods.HttpPost;
import org.apache.http.impl.nio.client.CloseableHttpAsyncClient;
import org.apache.http.impl.nio.client.HttpAsyncClients;

import java.io.IOException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

final class PushHttpTransport {

    static final int CONNECT_TIMEOUT_MILLIS = 2_000;
    static final int CONNECTION_REQUEST_TIMEOUT_MILLIS = 1_000;
    static final int RESPONSE_IDLE_TIMEOUT_MILLIS = 5_000;
    static final int ATTEMPT_TIMEOUT_MILLIS = 7_000;

    private final long attemptTimeoutMillis;
    private final long attemptTimeoutNanos;
    private final int connectTimeoutMillis;
    private final int responseIdleTimeoutMillis;
    private final int connectionRequestTimeoutMillis;

    PushHttpTransport() {
        this(ATTEMPT_TIMEOUT_MILLIS, CONNECT_TIMEOUT_MILLIS,
                RESPONSE_IDLE_TIMEOUT_MILLIS, CONNECTION_REQUEST_TIMEOUT_MILLIS);
    }

    PushHttpTransport(
            long attemptTimeoutMillis,
            int connectTimeoutMillis,
            int responseIdleTimeoutMillis,
            int connectionRequestTimeoutMillis) {
        if (attemptTimeoutMillis <= 0 || connectTimeoutMillis <= 0
                || responseIdleTimeoutMillis <= 0 || connectionRequestTimeoutMillis <= 0) {
            throw new IllegalArgumentException("Web Push HTTP timeouts must be positive.");
        }
        this.attemptTimeoutMillis = attemptTimeoutMillis;
        this.attemptTimeoutNanos = TimeUnit.MILLISECONDS.toNanos(attemptTimeoutMillis);
        this.connectTimeoutMillis = connectTimeoutMillis;
        this.responseIdleTimeoutMillis = responseIdleTimeoutMillis;
        this.connectionRequestTimeoutMillis = connectionRequestTimeoutMillis;
    }

    long newAttemptDeadline() {
        return System.nanoTime() + attemptTimeoutNanos;
    }

    HttpResponse send(HttpPost request)
            throws IOException, InterruptedException, ExecutionException, PushDeliveryTimeoutException {
        return send(request, newAttemptDeadline());
    }

    HttpResponse send(HttpPost request, long deadlineNanos)
            throws IOException, InterruptedException, ExecutionException, PushDeliveryTimeoutException {
        RequestConfig requestConfig = RequestConfig.custom()
                .setConnectionRequestTimeout(connectionRequestTimeoutMillis)
                .setConnectTimeout(connectTimeoutMillis)
                .setSocketTimeout(responseIdleTimeoutMillis)
                .build();

        CloseableHttpAsyncClient client = HttpAsyncClients.custom()
                .setDefaultRequestConfig(requestConfig)
                .useSystemProperties()
                .build();
        Future<HttpResponse> response = null;
        try {
            client.start();
            long remainingNanos = deadlineNanos - System.nanoTime();
            if (remainingNanos <= 0) {
                throw new PushDeliveryTimeoutException(attemptTimeoutMillis);
            }
            response = client.execute(request, null);
            remainingNanos = deadlineNanos - System.nanoTime();
            if (remainingNanos <= 0) {
                throw new TimeoutException();
            }
            return response.get(remainingNanos, TimeUnit.NANOSECONDS);
        } catch (TimeoutException exception) {
            throw new PushDeliveryTimeoutException(attemptTimeoutMillis, exception);
        } finally {
            if (response != null && !response.isDone()) {
                response.cancel(true);
            }
            // Future cancellation is best-effort; closing this per-attempt client aborts its socket.
            client.close();
        }
    }
}

final class PushDeliveryTimeoutException extends IOException {

    PushDeliveryTimeoutException(long timeoutMillis) {
        super("Web Push provider did not respond within " + timeoutMillis + " ms.");
    }

    PushDeliveryTimeoutException(long timeoutMillis, Throwable cause) {
        super("Web Push provider did not respond within " + timeoutMillis + " ms.", cause);
    }
}
