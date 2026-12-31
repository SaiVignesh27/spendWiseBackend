package com.vekivo.budget;

import com.vekivo.common.Paging;
import com.vekivo.security.UserPrincipal;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/users/me/budgets/alerts")
public class BudgetAlertController {
    private static final int MAX_PAGE_SIZE = 200;
    private final BudgetAlertRepository alerts;

    public BudgetAlertController(BudgetAlertRepository alerts) {
        this.alerts = alerts;
    }

    /** Unread alerts, newest first, 200 per page at most. An alert stays here until the user marks it read. */
    @GetMapping
    List<BudgetAlertView> list(@AuthenticationPrincipal UserPrincipal principal,
                               @RequestParam(required = false) Integer page,
                               @RequestParam(required = false) Integer size) {
        return alerts.findByUserIdAndReadAtIsNullOrderByCreatedAtDescIdDesc(principal.id(),
                        Paging.of(page, size, MAX_PAGE_SIZE, MAX_PAGE_SIZE))
                .stream()
                .map(BudgetAlertView::from)
                .toList();
    }

    @GetMapping("/count")
    UnreadCount count(@AuthenticationPrincipal UserPrincipal principal) {
        return new UnreadCount(alerts.countByUserIdAndReadAtIsNull(principal.id()));
    }

    @PutMapping("/{id}/read")
    @Transactional
    BudgetAlertView markRead(@AuthenticationPrincipal UserPrincipal principal, @PathVariable UUID id) {
        BudgetAlert alert = alerts.findByIdAndUserId(id, principal.id())
                .orElseThrow(() -> new org.springframework.web.server.ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Notification not found"));
        alert.markRead(Instant.now());
        return BudgetAlertView.from(alerts.save(alert));
    }

    public record UnreadCount(long unread) {}
    public record BudgetAlertView(UUID id, UUID budgetId, String budgetName, int thresholdPercentage,
                                  BigDecimal spentAmount, Instant createdAt, Instant readAt) {
        static BudgetAlertView from(BudgetAlert alert) {
            return new BudgetAlertView(alert.getId(), alert.getBudget().getId(),
                    alert.getBudget().getName(), alert.getThresholdPercentage(),
                    alert.getSpentAmount(), alert.getCreatedAt(), alert.getReadAt());
        }
    }
}
