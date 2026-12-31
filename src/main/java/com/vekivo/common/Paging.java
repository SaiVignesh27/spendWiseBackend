package com.vekivo.common;

import org.springframework.data.domain.PageRequest;

/** Turns optional 0-based page/size request parameters into a safe PageRequest. */
public final class Paging {
    private Paging() {
    }

    public static PageRequest of(Integer page, Integer size, int defaultSize, int maxSize) {
        int safeSize = Math.min(Math.max(size == null ? defaultSize : size, 1), maxSize);
        // The row offset must fit an int, or the query fails with a 500.
        int safePage = Math.min(Math.max(page == null ? 0 : page, 0), Integer.MAX_VALUE / safeSize);
        return PageRequest.of(safePage, safeSize);
    }
}
