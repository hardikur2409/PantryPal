package com.pantrypal.service;

import com.pantrypal.model.Product;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.StructuredTaskScope;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Resolves a barcode into a Product.
 *
 * Demonstrates two Java 26-era concurrency features:
 *  - Virtual threads: the HttpClient runs its callback on a virtual thread,
 *    so we can have thousands of concurrent barcode lookups (e.g. someone
 *    doing a big pantry restock scan) without exhausting OS threads.
 *  - StructuredTaskScope: when resolving a product we race a remote lookup
 *    (Open Food Facts) against a local cache check, and use whichever
 *    finishes first / succeeds, with automatic cancellation of the loser.
 */
public class ProductLookupService {

    private final HttpClient client = HttpClient.newBuilder()
            .executor(java.util.concurrent.Executors.newVirtualThreadPerTaskExecutor())
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    /** Local cache so repeated scans of the same barcode don't hit the network. */
    private final Map<String, Product> cache = new ConcurrentHashMap<>();

    private static final Pattern NAME_PATTERN =
            Pattern.compile("\"product_name\"\\s*:\\s*\"([^\"]*)\"");
    private static final Pattern CATEGORY_PATTERN =
            Pattern.compile("\"categories\"\\s*:\\s*\"([^\"]*)\"");

    /**
     * Looks up a product by barcode, preferring the local cache and falling
     * back to the Open Food Facts public API. Uses StructuredTaskScope so
     * that the cache check and the network call are two subtasks of one
     * unit of work: if the cache hits, the still-in-flight HTTP call is
     * cancelled automatically when the scope closes.
     */
    public Optional<Product> lookup(String barcode) throws InterruptedException {
        try (var scope = new StructuredTaskScope.ShutdownOnSuccess<Optional<Product>>()) {
            scope.fork(() -> checkCache(barcode));
            scope.fork(() -> fetchRemote(barcode));

            scope.join();
            Optional<Product> result = scope.result(e -> new RuntimeException("Lookup failed", e));
            result.ifPresent(p -> cache.put(barcode, p));
            return result;
        }
    }

    private Optional<Product> checkCache(String barcode) {
        Product cached = cache.get(barcode);
        return Optional.ofNullable(cached);
    }

    private Optional<Product> fetchRemote(String barcode) {
        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create("https://world.openfoodfacts.org/api/v2/product/" + barcode + ".json"))
                    .timeout(Duration.ofSeconds(5))
                    .GET()
                    .build();

            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                return Optional.empty();
            }
            return parseProduct(barcode, response.body());
        } catch (Exception e) {
            // Network unavailable / offline demo mode: caller falls back to manual entry.
            return Optional.empty();
        }
    }

    /**
     * Minimal hand-rolled JSON field extraction to keep this project
     * dependency-free (no Jackson/Gson needed to compile or run). For a
     * production system you'd use a real JSON library.
     */
    private Optional<Product> parseProduct(String barcode, String json) {
        Matcher nameMatcher = NAME_PATTERN.matcher(json);
        if (!nameMatcher.find() || nameMatcher.group(1).isBlank()) {
            return Optional.empty();
        }
        String name = nameMatcher.group(1);

        Matcher categoryMatcher = CATEGORY_PATTERN.matcher(json);
        String category = categoryMatcher.find() ? categoryMatcher.group(1) : "Unknown";

        int shelfLifeDays = estimateShelfLife(category);
        return Optional.of(new Product(barcode, name, category, shelfLifeDays));
    }

    /** Very rough shelf-life heuristic by category, used when no explicit expiry is scanned. */
    private int estimateShelfLife(String category) {
        String c = category.toLowerCase();
        if (c.contains("dairy") || c.contains("milk")) return 7;
        if (c.contains("meat") || c.contains("fish")) return 3;
        if (c.contains("fruit") || c.contains("vegetable")) return 5;
        if (c.contains("bakery") || c.contains("bread")) return 4;
        if (c.contains("frozen")) return 90;
        if (c.contains("canned") || c.contains("can")) return 365;
        return 14; // sensible default for shelf-stable pantry goods
    }

    public Product manualEntry(String barcode, String name, String category, int shelfLifeDays) {
        Product product = new Product(barcode, name, category, shelfLifeDays);
        cache.put(barcode, product);
        return product;
    }
}
