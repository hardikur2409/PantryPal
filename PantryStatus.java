package com.pantrypal.model;

/**
 * Sealed hierarchy representing every possible freshness state a pantry item
 * can be in. Because the hierarchy is sealed, the compiler can verify that a
 * switch pattern-matching over PantryStatus is exhaustive -- no default
 * branch needed, and if a new state is ever added, every switch that forgot
 * to handle it will fail to compile instead of failing silently at runtime.
 */
public sealed interface PantryStatus permits
        PantryStatus.Fresh,
        PantryStatus.ExpiringSoon,
        PantryStatus.Expired {

    record Fresh(int daysLeft) implements PantryStatus {}

    record ExpiringSoon(int daysLeft) implements PantryStatus {}

    record Expired(int daysOverdue) implements PantryStatus {}

    /**
     * Derives a status from how many days remain until (or have passed
     * since) the estimated expiry date. Demonstrates modern switch pattern
     * matching with guarded patterns (Java 21+, still core to Java 26).
     */
    static PantryStatus fromDaysRemaining(long daysRemaining) {
        if (daysRemaining < 0) {
            return new Expired((int) -daysRemaining);
        } else if (daysRemaining <= 3) {
            return new ExpiringSoon((int) daysRemaining);
        } else {
            return new Fresh((int) daysRemaining);
        }
    }

    /**
     * Human-readable alert message for the dashboard / notification feed.
     */
    default String alertMessage() {
        return switch (this) {
            case Fresh f when f.daysLeft() > 14 -> "Aman, stok masih baru.";
            case Fresh f -> "Aman, " + f.daysLeft() + " hari lagi menuju perkiraan kedaluwarsa.";
            case ExpiringSoon e when e.daysLeft() <= 1 -> "⚠️ Segera pakai hari ini atau besok!";
            case ExpiringSoon e -> "⚠️ Mulai rencanakan pemakaian, " + e.daysLeft() + " hari lagi.";
            case Expired e -> "🗑️ Sudah lewat " + e.daysOverdue() + " hari, sebaiknya dibuang.";
        };
    }

    /**
     * Priority used to sort the dashboard feed: expired/expiring items float
     * to the top so the user sees what needs attention first.
     */
    default int urgencyRank() {
        return switch (this) {
            case Expired e -> 0;
            case ExpiringSoon e -> 1;
            case Fresh f -> 2;
        };
    }
}
