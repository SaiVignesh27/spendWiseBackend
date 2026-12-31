package com.vekivo.budget;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.Optional;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface BudgetAlertRepository extends JpaRepository<BudgetAlert, UUID> {
    /** Alerts the user has not read yet; page through them newest first. */
    @EntityGraph(attributePaths = "budget")
    List<BudgetAlert> findByUserIdAndReadAtIsNullOrderByCreatedAtDescIdDesc(UUID userId, Pageable page);
    long countByUserIdAndReadAtIsNull(UUID userId);
    @EntityGraph(attributePaths = "budget")
    Optional<BudgetAlert> findByIdAndUserId(UUID id, UUID userId);

    /** Every alert already raised for a user's budgets in one month, used to avoid duplicates in one query. */
    @Query("""
        select a.budget.id as budgetId, a.thresholdPercentage as thresholdPercentage
        from BudgetAlert a
        where a.budget.user.id = :userId and a.budget.budgetMonth = :month
        """)
    List<AlertKey> findAlertKeysByUserIdAndMonth(@Param("userId") UUID userId,
                                                 @Param("month") LocalDate month);

    /** Inserts an alert unless one already exists for this budget and threshold; returns rows inserted (0 or 1). */
    @Modifying
    @Query(value = """
        INSERT INTO budget_alerts (id, user_id, budget_id, threshold_percentage, spent_amount)
        VALUES (:id, :userId, :budgetId, :threshold, :spentAmount)
        ON CONFLICT (budget_id, threshold_percentage) DO NOTHING
        """, nativeQuery = true)
    int insertIfAbsent(@Param("id") UUID id, @Param("userId") UUID userId, @Param("budgetId") UUID budgetId,
                       @Param("threshold") int threshold, @Param("spentAmount") BigDecimal spentAmount);

    interface AlertKey {
        UUID getBudgetId();
        int getThresholdPercentage();
    }
}
