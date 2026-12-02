package com.vekivo.expense;

import com.vekivo.budget.BudgetService;
import com.vekivo.common.AppZone;
import com.vekivo.common.FlowLog;
import com.vekivo.expense.ExpenseController.ExpenseRequest;
import com.vekivo.expense.ExpenseController.ExpenseView;
import com.vekivo.user.User;
import com.vekivo.user.UserRepository;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class ExpenseService {
    private static final Logger LOG = LoggerFactory.getLogger(ExpenseService.class);
    /** Upper bound on rows returned by one list call, with or without a date range (newest rows win). */
    static final int MAX_LIST_ROWS = 1000;
    static final int MAX_SEARCH_LENGTH = 100;
    private static final Set<String> UPI_APPS = Set.of("GOOGLE_PAY", "PHONEPE", "PAYTM", "BHIM", "AMAZON_PAY", "OTHER");

    private final ExpenseRepository expenses;
    private final UserRepository users;
    private final BudgetService budgets;

    public ExpenseService(ExpenseRepository expenses, UserRepository users, BudgetService budgets) {
        this.expenses = expenses;
        this.users = users;
        this.budgets = budgets;
    }

    @Transactional(readOnly = true)
    public List<ExpenseView> list(UUID userId, Instant from, Instant to, String category, String q) {
        String search = likePattern(normalizeSearch(q));
        List<Expense> results;
        PageRequest page = PageRequest.of(0, MAX_LIST_ROWS);
        if (from != null && to != null && !from.isBefore(to)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "'from' must be before 'to'");
        }
        if (from == null && to == null) {
            // Without a range, return only the newest rows (older history needs a date range).
            results = FlowLog.step("expense.list", "query", () -> expenses.findRecentFiltered(
                    userId, normalize(category), search, page));
        } else {
            Instant start = from == null ? Instant.EPOCH : from;
            Instant end = to == null ? Instant.parse("9999-12-31T23:59:59Z") : to;
            // Newest first, capped at MAX_LIST_ROWS: a wide range returns its newest rows; narrow the range for the rest.
            results = FlowLog.step("expense.list", "query", () -> expenses.findFiltered(
                    userId, start, end, normalize(category), search, page));
        }
        LOG.info("flow=expense.list rows={}", results.size());
        return results.stream().map(ExpenseView::from).toList();
    }

    @Transactional
    public ExpenseView create(UUID userId, ExpenseRequest request) {
        String method = paymentMethod(request.paymentMethod());
        String platform = paymentPlatform(method, request.paymentPlatform());
        User user = users.getReferenceById(userId);
        Expense expense = new Expense(UUID.randomUUID(), user, request.item().trim(), request.amount(),
                CategoryNormalizer.normalize(request.category()), method, platform,
                blankToNull(request.transactionId()), request.expenseDateTime(), blankToNull(request.notes()));
        Expense saved = FlowLog.step("expense.create", "save", () -> expenses.save(expense));
        FlowLog.run("expense.create", "evaluate-budgets",
                () -> budgets.evaluateAlerts(userId, budgetMonth(saved.getExpenseDateTime())));
        LOG.info("flow=expense.create result=ok expense={}", saved.getId());
        return ExpenseView.from(saved);
    }

    @Transactional
    public ExpenseView update(UUID userId, UUID id, ExpenseRequest request) {
        Expense expense = ownedExpense(userId, id);
        LocalDate oldMonth = budgetMonth(expense.getExpenseDateTime());
        String method = paymentMethod(request.paymentMethod());
        String platform = paymentPlatform(method, request.paymentPlatform());
        expense.update(request.item().trim(), request.amount(), CategoryNormalizer.normalize(request.category()),
                method, platform, blankToNull(request.transactionId()),
                request.expenseDateTime(), blankToNull(request.notes()));
        FlowLog.run("expense.update", "evaluate-budgets", () -> {
            budgets.evaluateAlerts(userId, oldMonth);
            LocalDate newMonth = budgetMonth(expense.getExpenseDateTime());
            if (!newMonth.equals(oldMonth)) budgets.evaluateAlerts(userId, newMonth);
        });
        LOG.info("flow=expense.update result=ok expense={}", id);
        return ExpenseView.from(expense);
    }

    @Transactional
    public void delete(UUID userId, UUID id) {
        Expense expense = ownedExpense(userId, id);
        LocalDate month = budgetMonth(expense.getExpenseDateTime());
        FlowLog.run("expense.delete", "delete", () -> expenses.delete(expense));
        FlowLog.run("expense.delete", "evaluate-budgets", () -> budgets.evaluateAlerts(userId, month));
        LOG.info("flow=expense.delete result=ok expense={}", id);
    }

    private Expense ownedExpense(UUID userId, UUID id) {
        return expenses.findByIdAndUserId(id, userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Expense not found"));
    }

    private String normalize(String category) {
        return category == null || category.isBlank() ? null : CategoryNormalizer.normalize(category);
    }

    /** Trimmed search text, or null when blank. Longer than MAX_SEARCH_LENGTH is a 400. */
    static String normalizeSearch(String q) {
        if (q == null || q.isBlank()) return null;
        String term = q.trim();
        if (term.length() > MAX_SEARCH_LENGTH) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "'q' must be at most " + MAX_SEARCH_LENGTH + " characters");
        }
        return term;
    }

    /**
     * Builds the bound LIKE pattern: lowercase, wrapped in %...%, with %, _ and the escape char '!'
     * escaped so user text matches literally. Returns null when there is no search.
     */
    static String likePattern(String term) {
        if (term == null) return null;
        String escaped = term.toLowerCase(Locale.ROOT)
                .replace("!", "!!")
                .replace("%", "!%")
                .replace("_", "!_");
        return "%" + escaped + "%";
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    /** Only the methods in PaymentFilter are stored, so analytics can always see every expense. */
    private String paymentMethod(String raw) {
        String method = raw.trim().toUpperCase(Locale.ROOT);
        if (!PaymentFilter.METHODS.contains(method)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unsupported payment method");
        }
        return method;
    }

    private String paymentPlatform(String method, String platform) {
        if (!"UPI".equals(method)) return null;
        String normalized = blankToNull(platform);
        if (normalized == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Choose the UPI app used for this payment");
        }
        if (!UPI_APPS.contains(normalized)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unsupported UPI app");
        }
        return normalized;
    }

    private LocalDate budgetMonth(Instant dateTime) {
        return AppZone.monthOf(dateTime);
    }
}
