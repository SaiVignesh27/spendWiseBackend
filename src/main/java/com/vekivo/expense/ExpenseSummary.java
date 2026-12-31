package com.vekivo.expense;

import java.math.BigDecimal;

/** Sum and row count over every expense matching a filter. */
public record ExpenseSummary(BigDecimal total, long count) {}
