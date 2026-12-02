package com.vekivo.budget;

import com.vekivo.expense.CategoryNormalizer;
import com.vekivo.budget.BudgetController.BudgetRequest;
import com.vekivo.budget.BudgetController.BudgetView;
import com.vekivo.common.AppZone;
import com.vekivo.common.FlowLog;
import com.vekivo.expense.ExpenseRepository;
import com.vekivo.user.User;
import com.vekivo.user.UserRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class BudgetService {
    private static final Logger LOG = LoggerFactory.getLogger(BudgetService.class);
    private static final String FLOW = "budget";

    private final BudgetRepository budgets;
    private final BudgetAlertRepository alerts;
    private final ExpenseRepository expenses;
    private final UserRepository users;

    public BudgetService(BudgetRepository budgets, BudgetAlertRepository alerts,
                         ExpenseRepository expenses, UserRepository users) {
        this.budgets = budgets;
        this.alerts = alerts;
        this.expenses = expenses;
        this.users = users;
    }

    @Transactional(readOnly = true)
    public List<BudgetView> list(UUID userId, LocalDate month) {
        Instant from = AppZone.startOfMonth(month);
        Instant to = AppZone.startOfNextMonth(month);
        Map<UUID, BigDecimal> spending = FlowLog.step(FLOW, "spending-query",
                () -> budgets.findMonthlySpendingByUserId(userId, month, from, to).stream()
                        .collect(Collectors.toMap(BudgetRepository.BudgetSpending::getBudgetId,
                                BudgetRepository.BudgetSpending::getSpentAmount)));
        List<BudgetView> views = FlowLog.step(FLOW, "budgets-query",
                () -> budgets.findAllByUserIdAndBudgetMonthOrderByNameAsc(userId, month).stream()
                        .map(budget -> view(budget, spending.getOrDefault(budget.getId(), BigDecimal.ZERO)))
                        .toList());
        LOG.info("flow=budget.list rows={}", views.size());
        return views;
    }

    @Transactional
    public BudgetView create(UUID userId, BudgetRequest request) {
        User user = users.getReferenceById(userId);
        Budget budget = new Budget(UUID.randomUUID(), user, request.name().trim(), clean(request.category()),
                request.budgetMonth().withDayOfMonth(1), request.amount(),
                request.alertPercentage() == null ? 80 : request.alertPercentage());
        Budget saved = FlowLog.step(FLOW, "save", () -> budgets.save(budget));
        evaluateAlerts(userId, saved.getBudgetMonth());
        LOG.info("flow=budget.create result=ok budget={}", saved.getId());
        return view(saved);
    }

    @Transactional
    public BudgetView update(UUID userId, UUID id, BudgetRequest request) {
        Budget budget = ownedBudget(userId, id);
        budget.update(request.name().trim(), clean(request.category()),
                request.budgetMonth().withDayOfMonth(1), request.amount(),
                request.alertPercentage() == null ? budget.getAlertPercentage() : request.alertPercentage());
        evaluateAlerts(userId, budget.getBudgetMonth());
        LOG.info("flow=budget.update result=ok budget={}", id);
        return view(budget);
    }

    @Transactional
    public void delete(UUID userId, UUID id) {
        budgets.delete(ownedBudget(userId, id));
        LOG.info("flow=budget.delete result=ok budget={}", id);
    }

    /**
     * Raises an alert for every budget at its own threshold and at 100%, whenever spend has crossed it.
     * Runs inside the caller's transaction, after the expense write, so it sees that write.
     */
    @Transactional
    public void evaluateAlerts(UUID userId, LocalDate month) {
        LocalDate budgetMonth = month.withDayOfMonth(1);
        // Lock first: concurrent evaluations for this user and month queue up here, so the spend read below
        // includes every expense committed before this one. Without the lock two writes could each miss the crossing.
        List<Budget> monthBudgets = FlowLog.step(FLOW, "alerts-lock",
                () -> budgets.lockByUserIdAndBudgetMonth(userId, budgetMonth));
        if (monthBudgets.isEmpty()) return;
        Instant from = AppZone.startOfMonth(budgetMonth);
        Instant to = AppZone.startOfNextMonth(budgetMonth);
        Map<UUID, BigDecimal> spending = FlowLog.step(FLOW, "alerts-spending-query",
                () -> budgets.findMonthlySpendingByUserId(userId, budgetMonth, from, to).stream()
                        .collect(Collectors.toMap(BudgetRepository.BudgetSpending::getBudgetId,
                                BudgetRepository.BudgetSpending::getSpentAmount)));
        Set<String> raised = null; // loaded once, and only if some threshold is actually crossed
        int newAlerts = 0;
        for (Budget budget : monthBudgets) {
            BigDecimal spent = spending.getOrDefault(budget.getId(), BigDecimal.ZERO);
            for (int threshold : alertThresholds(budget)) {
                boolean crossed = spent.multiply(BigDecimal.valueOf(100))
                        .compareTo(budget.getAmount().multiply(BigDecimal.valueOf(threshold))) >= 0;
                if (!crossed) continue;
                if (raised == null) raised = FlowLog.step(FLOW, "alerts-check", () -> raisedAlertKeys(userId, budgetMonth));
                if (raised.add(alertKey(budget.getId(), threshold))) {
                    // ON CONFLICT: a concurrent writer may have inserted this threshold already; that must not fail the expense.
                    newAlerts += alerts.insertIfAbsent(UUID.randomUUID(), userId, budget.getId(), threshold, spent);
                }
            }
        }
        if (newAlerts > 0) LOG.info("flow=budget.alerts month={} new={}", budgetMonth, newAlerts);
    }

    /** The budget's own threshold, plus 100% so an overspend is always reported. */
    static Set<Integer> alertThresholds(Budget budget) {
        // A set, not Set.of: when the budget's own threshold is already 100, Set.of would throw on the duplicate.
        return new LinkedHashSet<>(List.of(budget.getAlertPercentage(), 100));
    }

    private Set<String> raisedAlertKeys(UUID userId, LocalDate budgetMonth) {
        return alerts.findAlertKeysByUserIdAndMonth(userId, budgetMonth).stream()
                .map(key -> alertKey(key.getBudgetId(), key.getThresholdPercentage()))
                .collect(Collectors.toCollection(HashSet::new));
    }

    private static String alertKey(UUID budgetId, int threshold) {
        return budgetId + ":" + threshold;
    }

    private Budget ownedBudget(UUID userId, UUID id) {
        return budgets.findByIdAndUserId(id, userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Budget not found"));
    }

    private BudgetView view(Budget budget) {
        Instant from = AppZone.startOfMonth(budget.getBudgetMonth());
        Instant to = AppZone.startOfNextMonth(budget.getBudgetMonth());
        return view(budget, spentFor(budget, from, to));
    }

    private BudgetView view(Budget budget, BigDecimal spent) {
        BigDecimal percentage = spent.multiply(BigDecimal.valueOf(100))
                .divide(budget.getAmount(), 2, RoundingMode.HALF_UP);
        return new BudgetView(budget.getId(), budget.getName(), budget.getCategory(), budget.getBudgetMonth(),
                budget.getAmount(), spent, percentage, budget.getAlertPercentage());
    }

    private BigDecimal spentFor(Budget budget, Instant from, Instant to) {
        if (budget.getCategory() == null) {
            return expenses.sumByUserAndDateRange(budget.getUser().getId(), from, to);
        }
        return expenses.sumByUserAndCategoryAndDateRange(
                budget.getUser().getId(), budget.getCategory(), from, to);
    }

    private String clean(String value) {
        return value == null || value.isBlank() ? null : CategoryNormalizer.normalize(value);
    }
}
