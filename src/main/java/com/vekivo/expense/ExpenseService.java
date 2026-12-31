package com.vekivo.expense;

import com.vekivo.budget.BudgetService;
import com.vekivo.common.AppZone;
import com.vekivo.common.FlowLog;
import com.vekivo.common.Paging;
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
    /** Default and maximum page size of one list call, with or without a date range (newest rows first). */
    static final int MAX_LIST_ROWS = 1000;
    static final int MAX_SEARCH_LENGTH = 100;
    private static final Instant FAR_PAST = Instant.parse("0001-01-01T00:00:00Z");
    private static final Instant FAR_FUTURE = Instant.parse("9999-12-31T23:59:59Z");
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
    public List<ExpenseView> list(UUID userId, Instant from, Instant to, String category, String q,
                                  String paymentMethod, String paymentPlatform, Integer pageNumber, Integer size) {
        String search = likePattern(normalizeSearch(q));
        PaymentFilter payment = PaymentFilter.from(paymentMethod, paymentPlatform);
        PageRequest page = Paging.of(pageNumber, size, MAX_LIST_ROWS, MAX_LIST_ROWS);
        requireOrdered(from, to);
        List<Expense> results = FlowLog.step("expense.list", "query", () -> expenses.findFiltered(
                userId, start(from, to), end(to), normalize(category), search,
                payment.paymentMethod(), payment.paymentPlatform(), page));
        LOG.info("flow=expense.list rows={}", results.size());
        return results.stream().map(ExpenseView::from).toList();
    }

    /** Total and count over exactly the rows list() pages through. */
    @Transactional(readOnly = true)
    public ExpenseSummary summary(UUID userId, Instant from, Instant to, String category, String q,
                                  String paymentMethod, String paymentPlatform) {
        String search = likePattern(normalizeSearch(q));
        PaymentFilter payment = PaymentFilter.from(paymentMethod, paymentPlatform);
        requireOrdered(from, to);
        return FlowLog.step("expense.summary", "query", () -> expenses.summarize(
                userId, start(from, to), end(to), normalize(category), search,
                payment.paymentMethod(), payment.paymentPlatform()));
    }

    /** No range means all history; a lone 'to' starts at the epoch. */
    private static Instant start(Instant from, Instant to) {
        return from != null ? from : to == null ? FAR_PAST : Instant.EPOCH;
    }

    private static Instant end(Instant to) {
        return to == null ? FAR_FUTURE : to;
    }

    private void requireOrdered(Instant from, Instant to) {
        if (from != null && to != null && !from.isBefore(to)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "'from' must be before 'to'");
        }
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
    public static String normalizeSearch(String q) {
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
    public static String likePattern(String term) {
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
