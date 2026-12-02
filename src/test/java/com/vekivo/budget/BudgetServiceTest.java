package com.vekivo.budget;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.vekivo.expense.ExpenseRepository;
import com.vekivo.user.User;
import com.vekivo.user.UserRepository;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class BudgetServiceTest {
    @Mock
    private BudgetRepository budgets;
    @Mock
    private BudgetAlertRepository alerts;
    @Mock
    private ExpenseRepository expenses;
    @Mock
    private UserRepository users;

    @Test
    void calculatesBudgetUsageWithBigDecimalPrecision() {
        UUID userId = UUID.randomUUID();
        User user = new User(userId, "A User", "user@example.test", "hash", "USER", "ACTIVE");
        LocalDate month = LocalDate.of(2026, 11, 1);
        Budget budget = new Budget(UUID.randomUUID(), user, "Monthly", null, month, new BigDecimal("100.00"));
        when(budgets.findAllByUserIdAndBudgetMonthOrderByNameAsc(userId, month)).thenReturn(List.of(budget));
        BudgetRepository.BudgetSpending spending = org.mockito.Mockito.mock(BudgetRepository.BudgetSpending.class);
        when(spending.getBudgetId()).thenReturn(budget.getId());
        when(spending.getSpentAmount()).thenReturn(new BigDecimal("33.33"));
        when(budgets.findMonthlySpendingByUserId(
                org.mockito.ArgumentMatchers.eq(userId),
                org.mockito.ArgumentMatchers.eq(month),
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any()))
                .thenReturn(List.of(spending));

        BudgetService service = new BudgetService(budgets, alerts, expenses, users);
        BudgetController.BudgetView result = service.list(userId, month).getFirst();

        assertEquals(new BigDecimal("33.33"), result.spent());
        assertEquals(new BigDecimal("33.33"), result.percentage());
    }

    @Test
    void createsTheConfiguredThresholdAlertWhenReached() {
        UUID userId = UUID.randomUUID();
        User user = new User(userId, "A User", "user@example.test", "hash", "USER", "ACTIVE");
        LocalDate month = LocalDate.of(2026, 11, 1);
        Budget budget = new Budget(UUID.randomUUID(), user, "Monthly", null, month,
                new BigDecimal("100.00"), 75);
        when(budgets.lockByUserIdAndBudgetMonth(userId, month)).thenReturn(List.of(budget));
        BudgetRepository.BudgetSpending spending = org.mockito.Mockito.mock(BudgetRepository.BudgetSpending.class);
        when(spending.getBudgetId()).thenReturn(budget.getId());
        when(spending.getSpentAmount()).thenReturn(new BigDecimal("80.00"));
        when(budgets.findMonthlySpendingByUserId(
                org.mockito.ArgumentMatchers.eq(userId),
                org.mockito.ArgumentMatchers.eq(month), any(), any()))
                .thenReturn(List.of(spending));
        when(alerts.findAlertKeysByUserIdAndMonth(userId, month)).thenReturn(List.of());
        when(alerts.insertIfAbsent(any(), eq(userId), eq(budget.getId()), eq(75), any())).thenReturn(1);
        BudgetService service = new BudgetService(budgets, alerts, expenses, users);
        service.evaluateAlerts(userId, month);

        verify(alerts).insertIfAbsent(any(), eq(userId), eq(budget.getId()), eq(75),
                eq(new BigDecimal("80.00")));
    }

    @Test
    void duplicateAlertInsertIsANoOpAndDoesNotThrow() {
        UUID userId = UUID.randomUUID();
        User user = new User(userId, "A User", "user@example.test", "hash", "USER", "ACTIVE");
        LocalDate month = LocalDate.of(2026, 11, 1);
        Budget budget = new Budget(UUID.randomUUID(), user, "Monthly", null, month,
                new BigDecimal("100.00"), 75);
        when(budgets.lockByUserIdAndBudgetMonth(userId, month)).thenReturn(List.of(budget));
        BudgetRepository.BudgetSpending spending = org.mockito.Mockito.mock(BudgetRepository.BudgetSpending.class);
        when(spending.getBudgetId()).thenReturn(budget.getId());
        when(spending.getSpentAmount()).thenReturn(new BigDecimal("80.00"));
        when(budgets.findMonthlySpendingByUserId(eq(userId), eq(month), any(), any()))
                .thenReturn(List.of(spending));
        // Another transaction inserted the same (budget, threshold) after our pre-check: ON CONFLICT yields 0 rows.
        when(alerts.findAlertKeysByUserIdAndMonth(userId, month)).thenReturn(List.of());
        when(alerts.insertIfAbsent(any(), eq(userId), eq(budget.getId()), eq(75), any())).thenReturn(0);

        new BudgetService(budgets, alerts, expenses, users).evaluateAlerts(userId, month);

        verify(alerts).insertIfAbsent(any(), eq(userId), eq(budget.getId()), eq(75), any());
    }

    @Test
    void doesNotDuplicateAnAlertThatWasAlreadyRaised() {
        UUID userId = UUID.randomUUID();
        User user = new User(userId, "A User", "user@example.test", "hash", "USER", "ACTIVE");
        LocalDate month = LocalDate.of(2026, 11, 1);
        Budget budget = new Budget(UUID.randomUUID(), user, "Monthly", null, month,
                new BigDecimal("100.00"), 75);
        when(budgets.lockByUserIdAndBudgetMonth(userId, month)).thenReturn(List.of(budget));
        BudgetRepository.BudgetSpending spending = org.mockito.Mockito.mock(BudgetRepository.BudgetSpending.class);
        when(spending.getBudgetId()).thenReturn(budget.getId());
        when(spending.getSpentAmount()).thenReturn(new BigDecimal("90.00"));
        when(budgets.findMonthlySpendingByUserId(eq(userId), eq(month), any(), any()))
                .thenReturn(List.of(spending));
        BudgetAlertRepository.AlertKey existing = org.mockito.Mockito.mock(BudgetAlertRepository.AlertKey.class);
        when(existing.getBudgetId()).thenReturn(budget.getId());
        when(existing.getThresholdPercentage()).thenReturn(75);
        when(alerts.findAlertKeysByUserIdAndMonth(userId, month)).thenReturn(List.of(existing));

        new BudgetService(budgets, alerts, expenses, users).evaluateAlerts(userId, month);

        verify(alerts, never()).save(any());
    }

    @Test
    void anOverspendAlwaysRaisesThe100PercentAlertEvenWhenTheCustomThresholdIsLower() {
        UUID userId = UUID.randomUUID();
        User user = new User(userId, "A User", "user@example.test", "hash", "USER", "ACTIVE");
        LocalDate month = LocalDate.of(2026, 11, 1);
        Budget budget = new Budget(UUID.randomUUID(), user, "Monthly", null, month,
                new BigDecimal("100.00"), 80);
        when(budgets.lockByUserIdAndBudgetMonth(userId, month)).thenReturn(List.of(budget));
        BudgetRepository.BudgetSpending spending = org.mockito.Mockito.mock(BudgetRepository.BudgetSpending.class);
        when(spending.getBudgetId()).thenReturn(budget.getId());
        when(spending.getSpentAmount()).thenReturn(new BigDecimal("120.00"));
        when(budgets.findMonthlySpendingByUserId(eq(userId), eq(month), any(), any()))
                .thenReturn(List.of(spending));
        when(alerts.findAlertKeysByUserIdAndMonth(userId, month)).thenReturn(List.of());
        when(alerts.insertIfAbsent(any(), eq(userId), eq(budget.getId()), anyInt(), any())).thenReturn(1);

        new BudgetService(budgets, alerts, expenses, users).evaluateAlerts(userId, month);

        verify(alerts).insertIfAbsent(any(), eq(userId), eq(budget.getId()), eq(80), any());
        verify(alerts).insertIfAbsent(any(), eq(userId), eq(budget.getId()), eq(100), any());
    }

    @Test
    void aBudgetWithAThresholdOf100DoesNotRaiseTheSameAlertTwice() {
        UUID userId = UUID.randomUUID();
        User user = new User(userId, "A User", "user@example.test", "hash", "USER", "ACTIVE");
        LocalDate month = LocalDate.of(2026, 11, 1);
        Budget budget = new Budget(UUID.randomUUID(), user, "Monthly", null, month,
                new BigDecimal("100.00"), 100);
        when(budgets.lockByUserIdAndBudgetMonth(userId, month)).thenReturn(List.of(budget));
        BudgetRepository.BudgetSpending spending = org.mockito.Mockito.mock(BudgetRepository.BudgetSpending.class);
        when(spending.getBudgetId()).thenReturn(budget.getId());
        when(spending.getSpentAmount()).thenReturn(new BigDecimal("100.00"));
        when(budgets.findMonthlySpendingByUserId(eq(userId), eq(month), any(), any()))
                .thenReturn(List.of(spending));
        when(alerts.findAlertKeysByUserIdAndMonth(userId, month)).thenReturn(List.of());
        when(alerts.insertIfAbsent(any(), eq(userId), eq(budget.getId()), eq(100), any())).thenReturn(1);

        new BudgetService(budgets, alerts, expenses, users).evaluateAlerts(userId, month);

        verify(alerts).insertIfAbsent(any(), eq(userId), eq(budget.getId()), eq(100), any());
    }

    @Test
    void storesTheCanonicalCategoryOnCreate() {
        UUID userId = UUID.randomUUID();
        when(users.getReferenceById(userId)).thenReturn(
                new User(userId, "A User", "user@example.test", "hash", "USER", "ACTIVE"));
        when(budgets.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(expenses.sumByUserAndCategoryAndDateRange(any(), any(), any(), any())).thenReturn(BigDecimal.ZERO);
        BudgetService service = new BudgetService(budgets, alerts, expenses, users);

        BudgetController.BudgetView view = service.create(userId, new BudgetController.BudgetRequest(
                "Power", " Utilities ", LocalDate.of(2026, 11, 15), new BigDecimal("50.00"), null));

        assertEquals("Bills", view.category());
    }
}
