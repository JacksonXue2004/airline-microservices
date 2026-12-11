package com.yu.service;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Stands in for the fare, inventory and payment services on one local port, records what the booking
 * service asked them, and can be told to decline, fail or report an expired hold.
 */
final class Downstream {
    final Map<Long, Integer> quotes = new ConcurrentHashMap<>();
    final List<String> settles = new CopyOnWriteArrayList<>();
    final List<String> refunds = new CopyOnWriteArrayList<>();
    final Set<String> expiredHolds = ConcurrentHashMap.newKeySet();
    final Set<Long> missingFlights = ConcurrentHashMap.newKeySet();
    volatile boolean holdAccepted = true;
    volatile int holdStatus = 200;
    volatile int settleStatus = 200;
    volatile int refundStatus = 200;
    private final HttpServer server;

    Downstream() {
        try {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        server.createContext("/", this::handle);
        server.start();
    }

    String url() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    void stop() {
        server.stop(0);
    }

    void reset() {
        holdAccepted = true;
        holdStatus = settleStatus = refundStatus = 200;
    }

    List<String> settlesFor(String booking) {
        return settles.stream().filter(s -> s.startsWith(booking + " ")).toList();
    }

    long refundsFor(String booking) {
        return refunds.stream().filter(booking::equals).count();
    }

    private void handle(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getPath();
        String[] parts = path.split("/");
        int status = 200;
        String body = "";
        if (path.startsWith("/internal/quotes/")) {
            long flight = Long.parseLong(parts[3]);
            quotes.merge(flight, 1, Integer::sum);
            if (missingFlights.contains(flight)) status = 404;
            body = """
                    {"id":"%s","flightId":%d,"flightNumber":"TS%d","departure":"2026-12-20T08:00",
                     "fareUsd":120.05,"initialSeats":10,"validUntil":"%s"}
                    """.formatted(UUID.randomUUID(), flight, flight, Instant.now().plusSeconds(900));
        } else if (path.matches("/internal/holds/[^/]+/settle")) {
            boolean paid = "paid=true".equals(exchange.getRequestURI().getQuery());
            settles.add(parts[3] + " paid=" + paid);
            status = settleStatus;
            body = String.valueOf(paid && !expiredHolds.contains(parts[3]));
        } else if (path.matches("/internal/holds/[^/]+")) {
            status = holdStatus;
            body = String.valueOf(holdAccepted);
        } else if (path.matches("/internal/payments/[^/]+/refund")) {
            refunds.add(parts[3]);
            status = refundStatus;
        } else {
            status = 404;
        }
        exchange.getRequestBody().readAllBytes();
        byte[] bytes = status == 200 ? body.getBytes(StandardCharsets.UTF_8) : new byte[0];
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
        if (bytes.length > 0) exchange.getResponseBody().write(bytes);
        exchange.close();
    }
}
