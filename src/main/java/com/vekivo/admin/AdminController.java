package com.vekivo.admin;

import com.vekivo.budget.Budget;
import com.vekivo.budget.BudgetController.BudgetView;
import com.vekivo.budget.BudgetService;
import com.vekivo.common.AppZone;
import com.vekivo.common.FlowLog;
import com.vekivo.common.Paging;
import com.vekivo.expense.ExpenseController.ExpenseView;
import com.vekivo.expense.ExpenseRepository;
import com.vekivo.expense.ExpenseService;
import com.vekivo.expense.ExpenseSummary;
import com.vekivo.expense.MonthlyTrend;
import com.vekivo.expense.PaymentFilter;
import com.vekivo.auth.AuthService;
import com.vekivo.security.UserPrincipal;
import com.vekivo.user.User;
import com.vekivo.user.UserRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/admin")
public class AdminController {
    private static final String OVERVIEW = "admin.overview";

    private final UserRepository users;
    private final ExpenseRepository expenses;
    private final com.vekivo.budget.BudgetRepository budgets;
    private final ExpenseService expenseService;
    private final AuthService authService;
    private final BudgetService budgetService;

    static final int USERS_DEFAULT_PAGE_SIZE = 50;
    static final int USERS_MAX_PAGE_SIZE = 200;
    private static final int EXPENSES_MAX_PAGE_SIZE = 500;

    public AdminController(UserRepository users, ExpenseRepository expenses,
                           com.vekivo.budget.BudgetRepository budgets,
                           ExpenseService expenseService, AuthService authService,
                           BudgetService budgetService) {
        this.users = users;
        this.expenses = expenses;
        this.budgets = budgets;
        this.expenseService = expenseService;
        this.authService = authService;
        this.budgetService = budgetService;
    }

    /** One call for the admin account view: profile, this month's spend, budgets and latest expenses. */
    @GetMapping("/users/{userId}/overview")
    @Transactional(readOnly = true)
    AccountOverview overview(@AuthenticationPrincipal UserPrincipal principal, @PathVariable UUID userId) {
        User owner = requireManagedUser(principal, userId);
        LocalDate month = AppZone.currentMonth();
        Instant from = AppZone.startOfMonth(month);
        Instant to = AppZone.startOfNextMonth(month);
        BigDecimal spent = FlowLog.step(OVERVIEW, "spent", () -> expenses.sumByUserAndDateRange(userId, from, to));
        List<BudgetView> budgetList = FlowLog.step(OVERVIEW, "budgets", () -> budgetService.list(userId, month));
        List<AdminExpenseView> recent = FlowLog.step(OVERVIEW, "recent", () ->
                expenses.findTop20ByUserIdOrderByExpenseDateTimeDesc(userId).stream().map(AdminExpenseView::from).toList());
        // Same rule as the user's dashboard: the overall budget, or the sum of category budgets when none is overall.
        BigDecimal monthlyBudget = budgetList.stream().filter(item -> item.category() == null)
                .map(BudgetView::amount).findFirst()
                .orElseGet(() -> budgetList.stream().map(BudgetView::amount).reduce(BigDecimal.ZERO, BigDecimal::add));
        return new AccountOverview(UserView.from(owner), month, spent, monthlyBudget, budgetList, recent);
    }

    @GetMapping("/dashboard")
    @Transactional(readOnly = true)
    AdminDashboard dashboard() {
        Instant now = Instant.now();
        LocalDate currentMonth = AppZone.currentMonth();
        Instant monthStart = AppZone.startOfMonth(currentMonth);
        Instant nextMonthStart = AppZone.startOfNextMonth(currentMonth);

        List<YearMonth> months = MonthlyTrend.lastSixMonths(currentMonth);
        Map<String, BigDecimal> totals = MonthlyTrend.totalsByMonth(expenses.sumMonthlyAll(
                MonthlyTrend.startOfMonth(months.getFirst()), MonthlyTrend.startOfMonth(months.getLast().plusMonths(1))));
        List<MonthlyTotal> spendingTrend = months.stream()
                .map(month -> new MonthlyTotal(month.toString(), totals.getOrDefault(month.toString(), BigDecimal.ZERO)))
                .toList();

        List<com.vekivo.budget.BudgetRepository.BudgetSpending> currentBudgets =
                budgets.findMonthlySpending(currentMonth, monthStart, nextMonthStart);
        long budgetsAtRisk = 0;
        long budgetsOverLimit = 0;
        BigDecimal totalBudgetUtilization = BigDecimal.ZERO;
        for (com.vekivo.budget.BudgetRepository.BudgetSpending budget : currentBudgets) {
            BigDecimal percentage = budget.getSpentAmount().multiply(BigDecimal.valueOf(100))
                    .divide(budget.getBudgetAmount(), 2, RoundingMode.HALF_UP);
            totalBudgetUtilization = totalBudgetUtilization.add(percentage);
            if (isAtRisk(percentage, budget.getAlertPercentage())) budgetsAtRisk++;
            if (percentage.compareTo(BigDecimal.valueOf(100)) >= 0) budgetsOverLimit++;
        }
        BigDecimal averageBudgetUtilization = currentBudgets.isEmpty()
                ? BigDecimal.ZERO
                : totalBudgetUtilization.divide(BigDecimal.valueOf(currentBudgets.size()), 2, RoundingMode.HALF_UP);

        List<TopSpenderView> topSpenders = expenses.findTopSpenders(
                        monthStart, nextMonthStart, PageRequest.of(0, 5)).stream()
                .map(spender -> new TopSpenderView(spender.getUserId(), spender.getFullName(),
                        spender.getEmail(), spender.getAmount()))
                .toList();
        List<AdminExpenseView> recentActivity = expenses.findTop10ByOrderByExpenseDateTimeDesc().stream()
                .map(AdminExpenseView::from)
                .toList();

        return new AdminDashboard(
                expenses.countUsersWithExpensesSince(now.minusSeconds(30L * 24 * 60 * 60)),
                users.countByCreatedAtGreaterThanEqualAndCreatedAtLessThan(monthStart, nextMonthStart),
                currentBudgets.size(), budgetsAtRisk, budgetsOverLimit, averageBudgetUtilization,
                spendingTrend,
                expenses.sumAllByCategoryAndDateRange(monthStart, nextMonthStart).stream()
                        .map(total -> new CategoryTotal(total.getCategory(), total.getAmount())).toList(),
                topSpenders, recentActivity);
    }

    /** A budget is at risk once its utilization reaches its own alert threshold (null falls back to the default). */
    static boolean isAtRisk(BigDecimal utilizationPercent, Integer alertPercentage) {
        int threshold = alertPercentage == null ? Budget.DEFAULT_ALERT_PERCENTAGE : alertPercentage;
        return utilizationPercent.compareTo(BigDecimal.valueOf(threshold)) >= 0;
    }

    /** Newest first. Without page/size this returns the first 50 users; size is capped at 200. */
    @GetMapping("/users")
    List<UserView> listUsers(@RequestParam(required = false) Integer page,
                             @RequestParam(required = false) Integer size,
                             @RequestParam(required = false) String q,
                             @RequestParam(required = false) String status,
                             @RequestParam(required = false) String role) {
        return users.search(userSearch(q), oneOf("status", status, "ACTIVE", "INACTIVE"),
                        oneOf("role", role, "USER", "ADMIN"), usersPageRequest(page, size))
                .stream().map(UserView::from).toList();
    }

    @GetMapping("/users/count")
    UserCount countUsers(@RequestParam(required = false) String q,
                         @RequestParam(required = false) String status,
                         @RequestParam(required = false) String role) {
        return new UserCount(users.countMatching(userSearch(q), oneOf("status", status, "ACTIVE", "INACTIVE"),
                oneOf("role", role, "USER", "ADMIN")));
    }

    private static String userSearch(String q) {
        return ExpenseService.likePattern(ExpenseService.normalizeSearch(q));
    }

    /** Null when blank; a 400 when it is not one of the allowed values. */
    static String oneOf(String name, String value, String... allowed) {
        if (value == null || value.isBlank()) return null;
        if (!List.of(allowed).contains(value)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "'" + name + "' must be " + String.join(" or ", allowed));
        }
        return value;
    }

    static PageRequest usersPageRequest(Integer page, Integer size) {
        return Paging.of(page, size, USERS_DEFAULT_PAGE_SIZE, USERS_MAX_PAGE_SIZE)
                .withSort(Sort.by(Sort.Direction.DESC, "createdAt", "id"));
    }

    @PostMapping("/users")
    @ResponseStatus(HttpStatus.CREATED)
    com.vekivo.auth.AuthController.UserView createUser(@Valid @RequestBody CreateUserRequest request) {
        com.vekivo.auth.AuthController.UserView created =
                authService.createUser(request.fullName(), request.email(), request.password());
        return created;
    }

    @PutMapping("/users/{userId}")
    com.vekivo.auth.AuthController.UserView updateUser(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable UUID userId,
            @Valid @RequestBody UpdateUserRequest request) {
        User user = requireManagedUser(principal, userId);
        if (!"USER".equals(user.getRole())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "Administrators can only edit regular user accounts");
        }
        com.vekivo.auth.AuthController.UserView updated = authService.updateManagedUser(principal.id(), userId,
                request.fullName(), request.email(), request.newPassword(), request.adminCurrentPassword());
        return updated;
    }

    @PutMapping("/users/{userId}/status")
    com.vekivo.auth.AuthController.UserView updateUserStatus(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable UUID userId,
            @Valid @RequestBody UpdateUserStatusRequest request) {
        User user = requireManagedUser(principal, userId);
        if (!"USER".equals(user.getRole())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "Administrators can only change regular user account status");
        }
        com.vekivo.auth.AuthController.UserView updated = authService.updateManagedUserStatus(userId, request.status());
        return updated;
    }

    @GetMapping("/users/{userId}/expenses")
    @Transactional(readOnly = true)
    List<AdminExpenseView> recentExpenses(@AuthenticationPrincipal UserPrincipal principal,
                                          @PathVariable UUID userId,
                                          @RequestParam(required = false) Instant from,
                                          @RequestParam(required = false) Instant to,
                                          @RequestParam(required = false) String category,
                                          @RequestParam(required = false) String q,
                                          @RequestParam(required = false) String paymentMethod,
                                          @RequestParam(required = false) String paymentPlatform,
                                          @RequestParam(required = false) Integer page,
                                          @RequestParam(required = false) Integer size) {
        User owner = requireManagedUser(principal, userId);
        int capped = size == null ? EXPENSES_MAX_PAGE_SIZE : Math.min(size, EXPENSES_MAX_PAGE_SIZE);
        return expenseService.list(userId, from, to, category, q, paymentMethod, paymentPlatform, page, capped)
                .stream().map(expense -> AdminExpenseView.from(expense, owner)).toList();
    }

    @GetMapping("/users/{userId}/expenses/summary")
    ExpenseSummary expenseSummary(@AuthenticationPrincipal UserPrincipal principal,
                                  @PathVariable UUID userId,
                                  @RequestParam(required = false) Instant from,
                                  @RequestParam(required = false) Instant to,
                                  @RequestParam(required = false) String category,
                                  @RequestParam(required = false) String q,
                                  @RequestParam(required = false) String paymentMethod,
                                  @RequestParam(required = false) String paymentPlatform) {
        requireManagedUser(principal, userId);
        return expenseService.summary(userId, from, to, category, q, paymentMethod, paymentPlatform);
    }

    @PostMapping("/users/{userId}/expenses")
    @ResponseStatus(HttpStatus.CREATED)
    AdminExpenseView createExpense(@AuthenticationPrincipal UserPrincipal principal,
                                   @PathVariable UUID userId, @Valid @RequestBody
                                   com.vekivo.expense.ExpenseController.ExpenseRequest request) {
        User owner = requireManagedUser(principal, userId);
        ExpenseView expense = expenseService.create(userId, request);
        return AdminExpenseView.from(expense, owner);
    }

    @org.springframework.web.bind.annotation.PutMapping("/users/{userId}/expenses/{expenseId}")
    AdminExpenseView updateExpense(@AuthenticationPrincipal UserPrincipal principal,
                                   @PathVariable UUID userId, @PathVariable UUID expenseId,
                                   @Valid @RequestBody
                                   com.vekivo.expense.ExpenseController.ExpenseRequest request) {
        User owner = requireManagedUser(principal, userId);
        ExpenseView expense = expenseService.update(userId, expenseId, request);
        return AdminExpenseView.from(expense, owner);
    }

    @org.springframework.web.bind.annotation.DeleteMapping("/users/{userId}/expenses/{expenseId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void deleteExpense(@AuthenticationPrincipal UserPrincipal principal,
                       @PathVariable UUID userId, @PathVariable UUID expenseId) {
        requireManagedUser(principal, userId);
        expenseService.delete(userId, expenseId);
    }

    @GetMapping("/users/{userId}/analytics")
    AnalyticsSummary analytics(@AuthenticationPrincipal UserPrincipal principal,
                               @PathVariable UUID userId,
                               @RequestParam(required = false) String paymentMethod,
                               @RequestParam(required = false) String paymentPlatform) {
        requireManagedUser(principal, userId);
        PaymentFilter filter = PaymentFilter.from(paymentMethod, paymentPlatform);
        LocalDate current = AppZone.currentMonth();
        List<YearMonth> months = MonthlyTrend.lastSixMonths(current);
        Map<String, BigDecimal> totals = MonthlyTrend.totalsByMonth(expenses.sumMonthlyByUserFiltered(
                userId, MonthlyTrend.startOfMonth(months.getFirst()),
                MonthlyTrend.startOfMonth(months.getLast().plusMonths(1)),
                filter.paymentMethod(), filter.paymentPlatform()));
        List<MonthlyTotal> monthly = months.stream()
                .map(month -> new MonthlyTotal(month.toString(), totals.getOrDefault(month.toString(), BigDecimal.ZERO)))
                .toList();
        Instant start = AppZone.startOfMonth(current);
        Instant end = AppZone.startOfNextMonth(current);
        List<CategoryTotal> categories = expenses.sumByUserAndCategoryAndDateRangeFiltered(
                userId, start, end, filter.paymentMethod(), filter.paymentPlatform()).stream()
                .map(total -> new CategoryTotal(total.getCategory(), total.getAmount())).toList();
        return new AnalyticsSummary(monthly, categories);
    }

    /** Admins manage regular accounts only: never themselves, and never another admin. */
    private User requireManagedUser(UserPrincipal principal, UUID userId) {
        if (principal.id().equals(userId)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "Administrators can only manage other accounts");
        }
        User target = users.findById(userId).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found"));
        if (!"USER".equals(target.getRole())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "Administrators can only manage regular user accounts");
        }
        return target;
    }

    public record UserCount(long total) {}
    public record CreateUserRequest(@NotBlank @Size(max = 100) String fullName,
                                    @NotBlank @Email @Size(max = 255) String email,
                                    @NotBlank @Size(max = 72) String password) {}
    public record UpdateUserRequest(@NotBlank @Size(max = 100) String fullName,
                                    @NotBlank @Email @Size(max = 255) String email,
                                    @Size(max = 72) String newPassword,
                                    @Size(max = 72) String adminCurrentPassword) {}
    public record UpdateUserStatusRequest(
            @NotBlank @Pattern(regexp = "ACTIVE|INACTIVE") String status) {}
    public record AdminDashboard(long activeAccountsLast30Days, long newAccountsThisMonth,
                                 long monthlyBudgetsTracked, long budgetsAtRisk, long budgetsOverLimit,
                                 BigDecimal averageBudgetUtilization, List<MonthlyTotal> spendingTrend,
                                 List<CategoryTotal> categoryBreakdown, List<TopSpenderView> topSpenders,
                                 List<AdminExpenseView> recentActivity) {}
    public record MonthlyTotal(String month, BigDecimal amount) {}
    public record CategoryTotal(String category, BigDecimal amount) {}
    public record TopSpenderView(UUID userId, String fullName, String email, BigDecimal amount) {}
    public record AnalyticsSummary(List<MonthlyTotal> monthlyTrend, List<CategoryTotal> categoryBreakdown) {}
    public record AccountOverview(UserView user, LocalDate month, BigDecimal monthSpend, BigDecimal monthlyBudget,
                                  List<BudgetView> budgets, List<AdminExpenseView> recentExpenses) {}
    public record UserView(UUID id, String fullName, String email, String role, String status, Instant createdAt) {
        public static UserView from(User user) {
            return new UserView(user.getId(), user.getFullName(), user.getEmail(), user.getRole(),
                    user.getStatus(), user.getCreatedAt());
        }
    }
    public record AdminExpenseView(UUID id, String item, BigDecimal amount, String category,
                                   String paymentMethod, String paymentPlatform, String transactionId, Instant expenseDateTime,
                                   String notes, UUID userId, String userFullName, String userEmail) {
        static AdminExpenseView from(com.vekivo.expense.Expense expense) {
            return new AdminExpenseView(expense.getId(), expense.getItem(), expense.getAmount(),
                    expense.getCategory(), expense.getPaymentMethod(), expense.getPaymentPlatform(),
                    expense.getTransactionId(),
                    expense.getExpenseDateTime(), expense.getNotes(), expense.getUser().getId(),
                    expense.getUser().getFullName(), expense.getUser().getEmail());
        }

        static AdminExpenseView from(ExpenseView expense, User owner) {
            return new AdminExpenseView(expense.id(), expense.item(), expense.amount(), expense.category(),
                    expense.paymentMethod(), expense.paymentPlatform(), expense.transactionId(),
                    expense.expenseDateTime(),
                    expense.notes(), owner.getId(), owner.getFullName(), owner.getEmail());
        }
    }
}
