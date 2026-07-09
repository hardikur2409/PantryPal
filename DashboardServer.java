package com.pantrypal.web;

import com.pantrypal.model.PantryItem;
import com.pantrypal.model.PantryStatus;
import com.pantrypal.model.Product;
import com.pantrypal.service.PantryService;
import com.pantrypal.service.ProductLookupService;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.stream.Collectors;

/**
 * Minimal HTTP server exposing:
 *   GET  /api/pantry       -> JSON feed of items + live status, most urgent first
 *   POST /api/pantry       -> add an item (barcode lookup via ProductLookupService)
 *   DELETE /api/pantry/{id}-> remove an item
 *   GET  /                 -> static dashboard (index.html)
 *
 * Runs on the JDK's built-in HttpServer, backed by a virtual-thread-per-task
 * executor so each request gets its own lightweight virtual thread -- no
 * thread pool tuning needed even under many simultaneous scans.
 */
public class DashboardServer {

    private final PantryService pantryService;
    private final ProductLookupService lookupService;
    private final HttpServer server;

    public DashboardServer(PantryService pantryService, ProductLookupService lookupService, int port) throws IOException {
        this.pantryService = pantryService;
        this.lookupService = lookupService;
        this.server = HttpServer.create(new InetSocketAddress(port), 0);
        this.server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());

        server.createContext("/api/pantry", this::handlePantryApi);
        server.createContext("/", this::handleStatic);
    }

    public void start() {
        server.start();
        System.out.println("PantryPal dashboard running at http://localhost:" + server.getAddress().getPort() + "/");
    }

    public void stop() {
        server.stop(0);
    }

    private void handlePantryApi(HttpExchange exchange) throws IOException {
        String method = exchange.getRequestMethod();
        String path = exchange.getRequestURI().getPath();

        try {
            switch (method) {
                case "GET" -> respondJson(exchange, 200, feedToJson(pantryService.dashboardFeed()));
                case "POST" -> handleAddItem(exchange);
                case "DELETE" -> handleRemoveItem(exchange, path);
                default -> respondJson(exchange, 405, "{\"error\":\"method not allowed\"}");
            }
        } catch (Exception e) {
            respondJson(exchange, 500, "{\"error\":\"" + e.getMessage() + "\"}");
        }
    }

    private void handleAddItem(HttpExchange exchange) throws Exception {
        String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        Map<String, String> fields = parseSimpleJson(body);

        String barcode = fields.getOrDefault("barcode", "manual-" + System.nanoTime());
        int quantity = Integer.parseInt(fields.getOrDefault("quantity", "1"));

        Product product;
        if (fields.containsKey("name")) {
            // manual entry path
            int shelfLife = Integer.parseInt(fields.getOrDefault("shelfLifeDays", "14"));
            product = lookupService.manualEntry(barcode, fields.get("name"),
                    fields.getOrDefault("category", "Unknown"), shelfLife);
        } else {
            product = lookupService.lookup(barcode)
                    .orElseThrow(() -> new IllegalArgumentException("Product not found for barcode " + barcode));
        }

        PantryItem item = pantryService.addItem(product, quantity);
        respondJson(exchange, 201, itemToJson(item, item.currentStatus()));
    }

    private void handleRemoveItem(HttpExchange exchange, String path) throws IOException {
        String id = path.substring(path.lastIndexOf('/') + 1);
        boolean removed = pantryService.removeItem(id);
        respondJson(exchange, removed ? 200 : 404, "{\"removed\":" + removed + "}");
    }

    private void handleStatic(HttpExchange exchange) throws IOException {
        String requestPath = exchange.getRequestURI().getPath();
        String resource = requestPath.equals("/") ? "/static/index.html" : "/static" + requestPath;

        try (InputStream in = getClass().getResourceAsStream(resource)) {
            if (in == null) {
                respondJson(exchange, 404, "{\"error\":\"not found\"}");
                return;
            }
            byte[] bytes = in.readAllBytes();
            exchange.getResponseHeaders().set("Content-Type", contentTypeFor(resource));
            exchange.sendResponseHeaders(200, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.getResponseBody().close();
        }
    }

    private String contentTypeFor(String resource) {
        if (resource.endsWith(".html")) return "text/html; charset=utf-8";
        if (resource.endsWith(".css")) return "text/css; charset=utf-8";
        if (resource.endsWith(".js")) return "application/javascript; charset=utf-8";
        return "application/octet-stream";
    }

    private void respondJson(HttpExchange exchange, int status, String json) throws IOException {
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.getResponseBody().close();
    }

    // ---- tiny hand-rolled JSON helpers (kept dependency-free on purpose) ----

    private String feedToJson(List<PantryService.PantryEntry> feed) {
        String items = feed.stream()
                .map(e -> itemToJson(e.item(), e.status()))
                .collect(Collectors.joining(","));
        return "[" + items + "]";
    }

    private String itemToJson(PantryItem item, PantryStatus status) {
        String statusType = switch (status) {
            case PantryStatus.Fresh f -> "FRESH";
            case PantryStatus.ExpiringSoon e -> "EXPIRING_SOON";
            case PantryStatus.Expired e -> "EXPIRED";
        };
        return """
                {"id":"%s","name":"%s","category":"%s","quantity":%d,\
                "estimatedExpiry":"%s","statusType":"%s","message":"%s"}\
                """.formatted(
                item.id(),
                escape(item.product().name()),
                escape(item.product().category()),
                item.quantity(),
                item.estimatedExpiry(),
                statusType,
                escape(status.alertMessage())
        );
    }

    private String escape(String s) {
        return s.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    private Map<String, String> parseSimpleJson(String body) {
        Map<String, String> map = new java.util.HashMap<>();
        var matcher = java.util.regex.Pattern.compile("\"(\\w+)\"\\s*:\\s*\"?([^\",}]+)\"?").matcher(body);
        while (matcher.find()) {
            map.put(matcher.group(1), matcher.group(2).trim());
        }
        return map;
    }
}
