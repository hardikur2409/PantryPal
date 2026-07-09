package com.pantrypal.service;

import com.pantrypal.model.PantryItem;
import com.pantrypal.model.PantryStatus;
import com.pantrypal.model.Product;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.SequencedMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * Holds the live state of everything currently in the pantry and exposes
 * read/write operations. Uses a SequencedMap (Java 21+) so we can cheaply
 * ask "what was added most recently / first" for the activity feed, in
 * addition to normal keyed lookups.
 */
public class PantryService {

    // LinkedHashMap implements SequencedMap (Java 21+), giving us cheap
    // access to insertion order (first/last added) alongside normal keyed
    // lookups. Access is guarded by `lock` since LinkedHashMap itself isn't
    // thread-safe.
    private final SequencedMap<String, PantryItem> items = new java.util.LinkedHashMap<>();
    private final Object lock = new Object();

    public PantryItem addItem(Product product, int quantity) {
        PantryItem item = PantryItem.newlyAdded(product, quantity);
        synchronized (lock) {
            items.put(item.id(), item);
        }
        return item;
    }

    public boolean removeItem(String itemId) {
        synchronized (lock) {
            return items.remove(itemId) != null;
        }
    }

    public List<PantryItem> allItems() {
        synchronized (lock) {
            return List.copyOf(items.values());
        }
    }

    /** Most recently added item, if any -- powered by SequencedMap's lastEntry(). */
    public PantryItem mostRecentlyAdded() {
        synchronized (lock) {
            Map.Entry<String, PantryItem> last = items.lastEntry();
            return last == null ? null : last.getValue();
        }
    }

    /**
     * Dashboard feed: every item paired with its live status, sorted so the
     * most urgent items (expired, then expiring soon, then fresh) appear
     * first. This is recomputed on every call since status is time-derived,
     * not stored.
     */
    public List<PantryEntry> dashboardFeed() {
        List<PantryItem> snapshot;
        synchronized (lock) {
            snapshot = List.copyOf(items.values());
        }
        return snapshot.stream()
                .map(item -> new PantryEntry(item, item.currentStatus()))
                .sorted(Comparator.comparingInt(entry -> entry.status().urgencyRank()))
                .collect(Collectors.toList());
    }

    /** Items that are expiring soon or already expired -- used to drive recipe suggestions. */
    public List<PantryEntry> needsAttention() {
        return dashboardFeed().stream()
                .filter(entry -> entry.status() instanceof PantryStatus.ExpiringSoon
                        || entry.status() instanceof PantryStatus.Expired)
                .toList();
    }

    public record PantryEntry(PantryItem item, PantryStatus status) {}
}
