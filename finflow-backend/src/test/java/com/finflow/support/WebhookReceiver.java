package com.finflow.support;

import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** A merchant's webhook endpoint: records what it receives and answers with a chosen status. */
public class WebhookReceiver implements AutoCloseable {

    public record Delivery(byte[] body, String signature, String event, String id) {
        public String text() {
            return new String(body, StandardCharsets.UTF_8);
        }
    }

    private final HttpServer server;
    private final List<Delivery> deliveries = new CopyOnWriteArrayList<>();
    private final ExecutorService handlers = Executors.newCachedThreadPool();
    private volatile int status = 200;
    private volatile CountDownLatch gate = new CountDownLatch(0);

    public WebhookReceiver() {
        try {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        server.createContext("/hook", exchange -> {
            deliveries.add(new Delivery(exchange.getRequestBody().readAllBytes(),
                    exchange.getRequestHeaders().getFirst("X-FinFlow-Signature"),
                    exchange.getRequestHeaders().getFirst("X-FinFlow-Event"),
                    exchange.getRequestHeaders().getFirst("X-FinFlow-Delivery")));
            try {
                gate.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            exchange.sendResponseHeaders(status, -1);
            exchange.close();
        });
        // More than one handler thread, so that a second delivery is seen while the first is held.
        server.setExecutor(handlers);
        server.start();
    }

    public String url() {
        return "http://127.0.0.1:" + server.getAddress().getPort() + "/hook";
    }

    public void respondWith(int status) {
        this.status = status;
    }

    /** Deliveries are recorded at once but not answered until the returned latch is released. */
    public CountDownLatch holdResponses() {
        gate = new CountDownLatch(1);
        return gate;
    }

    public List<Delivery> deliveries() {
        return deliveries;
    }

    @Override
    public void close() {
        gate.countDown();
        server.stop(0);
        handlers.shutdownNow();
    }
}
