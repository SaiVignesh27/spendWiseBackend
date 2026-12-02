package com.vekivo.expense;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

class CategoryNormalizerTest {
    @Test
    void foldsAliasesCaseInsensitivelyAndTrimmed() {
        assertEquals("Food", CategoryNormalizer.normalize("Dining"));
        assertEquals("Food", CategoryNormalizer.normalize("  dining "));
        assertEquals("Health", CategoryNormalizer.normalize("HEALTHCARE"));
        assertEquals("Bills", CategoryNormalizer.normalize("utilities"));
        assertEquals("Bills", CategoryNormalizer.normalize(" bills"));
        assertEquals("Food", CategoryNormalizer.normalize("food"));
    }

    @Test
    void keepsOtherValuesAndNull() {
        assertEquals("Transport", CategoryNormalizer.normalize("Transport"));
        assertEquals("my Custom", CategoryNormalizer.normalize("  my Custom "));
        assertNull(CategoryNormalizer.normalize(null));
    }
}
