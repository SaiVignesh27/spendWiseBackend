package com.vekivo.expense;

/** Folds duplicate category names into one canonical value. Keep in sync with V12__merge_duplicate_categories.sql. */
public final class CategoryNormalizer {
    private CategoryNormalizer() {}

    public static String normalize(String category) {
        if (category == null) {
            return null;
        }
        String trimmed = category.trim();
        return switch (trimmed.toLowerCase(java.util.Locale.ROOT)) {
            case "food", "dining" -> "Food";
            case "health", "healthcare" -> "Health";
            case "bills", "utilities" -> "Bills";
            default -> trimmed;
        };
    }
}
