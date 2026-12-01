package com.spendwise.expense;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

class PaymentMethodMigrationTest {
    private static final Pattern METHOD_CHECK = Pattern.compile(
            "ck_expenses_payment_method\\s+CHECK\\s*\\(payment_method IN \\(([^)]*)\\)\\)");

    @Test
    void migrationAllowsExactlyThePaymentMethodsTheAppAccepts() throws IOException {
        String sql;
        try (InputStream in = getClass().getResourceAsStream("/db/migration/V9__check_constraints.sql")) {
            assertNotNull(in, "V9 migration must be on the classpath");
            sql = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        Matcher m = METHOD_CHECK.matcher(sql);
        assertEquals(true, m.find(), "ck_expenses_payment_method check not found in V9");

        Set<String> fromMigration = new TreeSet<>();
        for (String token : m.group(1).split(",")) {
            fromMigration.add(token.trim().replace("'", ""));
        }
        assertEquals(new TreeSet<>(PaymentFilter.METHODS), fromMigration);
    }
}
