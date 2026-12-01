package com.spendwise.admin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.spendwise.budget.Budget;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class AdminControllerAtRiskTest {
    private static final BigDecimal SIXTY = new BigDecimal("60.00");

    @Test
    void budgetAtSixtyPercentWithFiftyPercentAlertIsAtRisk() {
        assertTrue(AdminController.isAtRisk(SIXTY, 50));
    }

    @Test
    void budgetAtSixtyPercentWithEightyPercentAlertIsNotAtRisk() {
        assertFalse(AdminController.isAtRisk(SIXTY, 80));
    }

    @Test
    void nullAlertFallsBackToTheBudgetDefault() {
        assertEquals(80, Budget.DEFAULT_ALERT_PERCENTAGE);
        assertFalse(AdminController.isAtRisk(SIXTY, null));
        assertTrue(AdminController.isAtRisk(new BigDecimal("85.00"), null));
    }
}
