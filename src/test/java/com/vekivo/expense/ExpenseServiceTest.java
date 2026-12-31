package com.vekivo.expense;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.vekivo.budget.BudgetService;
import com.vekivo.expense.ExpenseController.ExpenseRequest;
import com.vekivo.user.User;
import com.vekivo.user.UserRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.springframework.data.domain.Pageable;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

@ExtendWith(MockitoExtension.class)
class ExpenseServiceTest {
    @Mock
    private ExpenseRepository expenses;
    @Mock
    private UserRepository users;
    @Mock
    private BudgetService budgets;

    @Test
    void refusesToUpdateAnExpenseNotOwnedByTheUser() {
        UUID ownerId = UUID.randomUUID();
        UUID expenseId = UUID.randomUUID();
        when(expenses.findByIdAndUserId(expenseId, ownerId)).thenReturn(Optional.empty());

        ExpenseService service = new ExpenseService(expenses, users, budgets);
        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> service.delete(ownerId, expenseId));

        assertEquals(HttpStatus.NOT_FOUND, exception.getStatusCode());
    }

    @Test
    void requiresAnAppWhenPaymentMethodIsUpi() {
        UUID userId = UUID.randomUUID();
        ExpenseService service = new ExpenseService(expenses, users, budgets);
        ExpenseRequest request = new ExpenseRequest(
                "Groceries", new BigDecimal("100.00"), "Food", "UPI",
                null, null, Instant.parse("2026-11-24T05:00:00Z"), null);

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class, () -> service.create(userId, request));

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatusCode());
        verify(expenses, never()).save(any());
    }

    @Test
    void rejectsPaymentMethodsOutsideTheAllowedSet() {
        UUID userId = UUID.randomUUID();
        ExpenseService service = new ExpenseService(expenses, users, budgets);
        ExpenseRequest request = new ExpenseRequest(
                "Groceries", new BigDecimal("100.00"), "Food", "bitcoin",
                null, null, Instant.parse("2026-11-24T05:00:00Z"), null);

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class, () -> service.create(userId, request));

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatusCode());
        verify(expenses, never()).save(any());
    }

    @Test
    void capsTheUnrangedListToTheNewestThousandExpenses() {
        UUID userId = UUID.randomUUID();
        when(expenses.findFiltered(any(), any(), any(), any(), any(), any(), any(), any())).thenReturn(List.of());
        ExpenseService service = new ExpenseService(expenses, users, budgets);

        service.list(userId, null, null, null, null, null, null, null, null);

        org.mockito.ArgumentCaptor<Pageable> captor = org.mockito.ArgumentCaptor.forClass(Pageable.class);
        verify(expenses).findFiltered(org.mockito.ArgumentMatchers.eq(userId), any(), any(),
                org.mockito.ArgumentMatchers.isNull(), org.mockito.ArgumentMatchers.isNull(),
                org.mockito.ArgumentMatchers.isNull(), org.mockito.ArgumentMatchers.isNull(), captor.capture());
        assertEquals(1000, captor.getValue().getPageSize());
        assertEquals(0, captor.getValue().getPageNumber());
    }

    @Test
    void discardsPaymentPlatformForNonUpiMethods() {
        UUID userId = UUID.randomUUID();
        when(users.getReferenceById(userId)).thenReturn(
                new User(userId, "A User", "user@example.test", "hash", "USER", "ACTIVE"));
        when(expenses.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        ExpenseService service = new ExpenseService(expenses, users, budgets);
        ExpenseRequest request = new ExpenseRequest(
                "Groceries", new BigDecimal("100.00"), "Food", "CARD",
                "GOOGLE_PAY", null, Instant.parse("2026-11-24T05:00:00Z"), null);

        service.create(userId, request);

        org.mockito.ArgumentCaptor<Expense> captor = org.mockito.ArgumentCaptor.forClass(Expense.class);
        verify(expenses).save(captor.capture());
        assertNull(captor.getValue().getPaymentPlatform());
    }

    @Test
    void escapesLikeWildcardsAndLowercasesTheSearchTerm() {
        assertEquals("%50!%%", ExpenseService.likePattern("50%"));
        assertEquals("%a!_b%", ExpenseService.likePattern("a_b"));
        assertEquals("%wow!!%", ExpenseService.likePattern("WOW!"));
        assertEquals("%coffee%", ExpenseService.likePattern("Coffee"));
        assertNull(ExpenseService.likePattern(null));
    }

    @Test
    void passesTheTrimmedSearchTermToTheRepository() {
        UUID userId = UUID.randomUUID();
        when(expenses.findFiltered(any(), any(), any(), any(), any(), any(), any(), any())).thenReturn(List.of());
        ExpenseService service = new ExpenseService(expenses, users, budgets);

        service.list(userId, null, null, null, "  Coffee  ", null, null, null, null);

        org.mockito.ArgumentCaptor<String> captor = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(expenses).findFiltered(org.mockito.ArgumentMatchers.eq(userId), any(), any(),
                org.mockito.ArgumentMatchers.isNull(), captor.capture(), any(), any(), any());
        assertEquals("%coffee%", captor.getValue());
    }

    @Test
    void rejectsSearchTermLongerThanOneHundredCharacters() {
        UUID userId = UUID.randomUUID();
        ExpenseService service = new ExpenseService(expenses, users, budgets);
        String tooLong = "a".repeat(101);

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class, () -> service.list(userId, null, null, null, tooLong, null, null, null, null));

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatusCode());
        verify(expenses, never()).findFiltered(any(), any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void storesTheCanonicalCategoryOnCreateAndFiltersByIt() {
        UUID userId = UUID.randomUUID();
        when(users.getReferenceById(userId)).thenReturn(
                new User(userId, "A User", "user@example.test", "hash", "USER", "ACTIVE"));
        when(expenses.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(expenses.findFiltered(any(), any(), any(), any(), any(), any(), any(), any())).thenReturn(List.of());
        ExpenseService service = new ExpenseService(expenses, users, budgets);

        service.create(userId, new ExpenseRequest("Lunch", new BigDecimal("10.00"), " dining ", "CASH",
                null, null, Instant.parse("2026-11-24T05:00:00Z"), null));
        service.list(userId, null, null, "Healthcare", null, null, null, null, null);

        org.mockito.ArgumentCaptor<Expense> captor = org.mockito.ArgumentCaptor.forClass(Expense.class);
        verify(expenses).save(captor.capture());
        assertEquals("Food", captor.getValue().getCategory());
        verify(expenses).findFiltered(org.mockito.ArgumentMatchers.eq(userId), any(), any(),
                org.mockito.ArgumentMatchers.eq("Health"), any(), any(), any(), any());
    }

    @Test
    void listAndSummaryApplyTheSameFilters() {
        UUID userId = UUID.randomUUID();
        ExpenseService service = new ExpenseService(expenses, users, budgets);
        Instant from = Instant.parse("2026-11-01T00:00:00Z");
        Instant to = Instant.parse("2026-12-01T00:00:00Z");

        service.list(userId, from, to, "dining", " Tea ", null, "phonepe", 1, 20);
        service.summary(userId, from, to, "dining", " Tea ", null, "phonepe");

        verify(expenses).findFiltered(userId, from, to, "Food", "%tea%", "UPI", "PHONEPE",
                org.springframework.data.domain.PageRequest.of(1, 20));
        verify(expenses).summarize(userId, from, to, "Food", "%tea%", "UPI", "PHONEPE");
        assertThrows(ResponseStatusException.class,
                () -> service.summary(userId, null, null, null, null, "bitcoin", null));
        assertThrows(ResponseStatusException.class,
                () -> service.list(userId, null, null, null, null, "CASH", "PAYTM", null, null));
    }
}
