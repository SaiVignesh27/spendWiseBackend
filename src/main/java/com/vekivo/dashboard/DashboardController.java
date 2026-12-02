package com.vekivo.dashboard;

import com.vekivo.budget.BudgetRepository;
import com.vekivo.budget.Budget;
import com.vekivo.common.AppZone;
import com.vekivo.common.FlowLog;
import com.vekivo.expense.ExpenseController.ExpenseView;
import com.vekivo.expense.ExpenseRepository;
import com.vekivo.expense.MonthlyTrend;
import com.vekivo.expense.PaymentFilter;
import com.vekivo.salary.SalaryRecord;
import com.vekivo.salary.SalaryRecordRepository;
import com.vekivo.security.UserPrincipal;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/users/me")
public class DashboardController {
    private static final String DASHBOARD = "dashboard.summary";
    private static final String ANALYTICS = "dashboard.analytics";

    private final ExpenseRepository expenses;
    private final BudgetRepository budgets;
    private final SalaryRecordRepository salaries;

    public DashboardController(ExpenseRepository expenses, BudgetRepository budgets, SalaryRecordRepository salaries) {
        this.expenses = expenses;
        this.budgets = budgets;
        this.salaries = salaries;
    }

    @GetMapping("/dashboard")
    DashboardSummary summary(@AuthenticationPrincipal UserPrincipal principal) {
        LocalDate month = AppZone.currentMonth();
        Instant from = AppZone.startOfMonth(month);
        Instant to = AppZone.startOfNextMonth(month);
        // The four reads are independent; run them together so the request pays one database round trip.
        var spentF = FlowLog.async(DASHBOARD, "spent", () -> expenses.sumByUserAndDateRange(principal.id(), from, to));
        var salaryF = FlowLog.async(DASHBOARD, "salary", () -> salaries
                .findFirstByUserIdAndEffectiveFromLessThanEqualOrderByEffectiveFromDesc(
                        principal.id(), AppZone.today())
                .map(SalaryRecord::getTakeHomeSalary).orElse(BigDecimal.ZERO));
        var budgetsF = FlowLog.async(DASHBOARD, "budgets",
                () -> budgets.findAllByUserIdAndBudgetMonthOrderByNameAsc(principal.id(), month));
        var recentF = FlowLog.async(DASHBOARD, "recent", () -> expenses
                .findTop10ByUserIdOrderByExpenseDateTimeDesc(principal.id()).stream().map(ExpenseView::from).toList());
        BigDecimal spent = FlowLog.await(spentF);
        BigDecimal salary = FlowLog.await(salaryF);
        List<Budget> monthlyBudgets = FlowLog.await(budgetsF);
        BigDecimal budget = monthlyBudgets.stream()
                .filter(item -> item.getCategory() == null)
                .map(Budget::getAmount)
                .findFirst()
                .orElseGet(() -> monthlyBudgets.stream().map(Budget::getAmount)
                        .reduce(BigDecimal.ZERO, BigDecimal::add));
        List<ExpenseView> recent = FlowLog.await(recentF);
        return new DashboardSummary(month, salary, spent, salary.subtract(spent), budget, recent);
    }

    @GetMapping("/analytics")
    AnalyticsSummary analytics(@AuthenticationPrincipal UserPrincipal principal,
                               @RequestParam(required = false) String paymentMethod,
                               @RequestParam(required = false) String paymentPlatform) {
        PaymentFilter filter = PaymentFilter.from(paymentMethod, paymentPlatform);
        LocalDate current = AppZone.currentMonth();
        List<YearMonth> months = MonthlyTrend.lastSixMonths(current);
        Instant start = AppZone.startOfMonth(current);
        Instant end = AppZone.startOfNextMonth(current);
        var totalsF = FlowLog.async(ANALYTICS, "monthly-trend", () -> MonthlyTrend.totalsByMonth(
                expenses.sumMonthlyByUserFiltered(principal.id(), MonthlyTrend.startOfMonth(months.getFirst()),
                        MonthlyTrend.startOfMonth(months.getLast().plusMonths(1)),
                        filter.paymentMethod(), filter.paymentPlatform())));
        var categoriesF = FlowLog.async(ANALYTICS, "categories", () -> expenses
                .sumByUserAndCategoryAndDateRangeFiltered(
                        principal.id(), start, end, filter.paymentMethod(), filter.paymentPlatform()).stream()
                .map(total -> new CategoryTotal(total.getCategory(), total.getAmount())).toList());
        Map<String, BigDecimal> totals = FlowLog.await(totalsF);
        List<MonthlyTotal> monthly = months.stream()
                .map(month -> new MonthlyTotal(month.toString(), totals.getOrDefault(month.toString(), BigDecimal.ZERO)))
                .toList();
        List<CategoryTotal> categories = FlowLog.await(categoriesF);
        return new AnalyticsSummary(monthly, categories);
    }

    public record DashboardSummary(LocalDate month, BigDecimal monthlyIncome, BigDecimal monthSpend,
                                   BigDecimal netBalance, BigDecimal monthlyBudget, List<ExpenseView> recentExpenses) {}
    public record MonthlyTotal(String month, BigDecimal amount) {}
    public record CategoryTotal(String category, BigDecimal amount) {}
    public record AnalyticsSummary(List<MonthlyTotal> monthlyTrend, List<CategoryTotal> categoryBreakdown) {}
}
