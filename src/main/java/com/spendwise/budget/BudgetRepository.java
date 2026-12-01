package com.spendwise.budget;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface BudgetRepository extends JpaRepository<Budget, UUID> {
    List<Budget> findAllByUserIdAndBudgetMonthOrderByNameAsc(UUID userId, LocalDate budgetMonth);

    /**
     * Same rows, locked for the rest of the transaction. Alert evaluation takes this lock before summing spend,
     * so concurrent expense writes for one user and month run one after another and each sees the other's total.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from Budget b where b.user.id = :userId and b.budgetMonth = :month order by b.id")
    List<Budget> lockByUserIdAndBudgetMonth(@Param("userId") UUID userId, @Param("month") LocalDate month);
    Optional<Budget> findByIdAndUserId(UUID id, UUID userId);

    @Query("""
        select b.id as budgetId, b.amount as budgetAmount, b.alertPercentage as alertPercentage,
               coalesce(sum(e.amount), 0) as spentAmount
        from Budget b
        left join Expense e on e.user.id = b.user.id
          and e.expenseDateTime >= :from and e.expenseDateTime < :to
          and (b.category is null or e.category = b.category)
        where b.budgetMonth = :month
        group by b.id, b.amount, b.alertPercentage
        order by b.id
        """)
    List<BudgetSpending> findMonthlySpending(@Param("month") LocalDate month,
                                             @Param("from") Instant from,
                                             @Param("to") Instant to);

    @Query("""
        select b.id as budgetId, b.amount as budgetAmount, coalesce(sum(e.amount), 0) as spentAmount
        from Budget b
        left join Expense e on e.user.id = b.user.id
          and e.expenseDateTime >= :from and e.expenseDateTime < :to
          and (b.category is null or e.category = b.category)
        where b.user.id = :userId and b.budgetMonth = :month
        group by b.id, b.amount
        order by b.id
        """)
    List<BudgetSpending> findMonthlySpendingByUserId(@Param("userId") UUID userId,
                                                     @Param("month") LocalDate month,
                                                     @Param("from") Instant from,
                                                     @Param("to") Instant to);

    interface BudgetSpending {
        UUID getBudgetId();
        BigDecimal getBudgetAmount();
        Integer getAlertPercentage();
        BigDecimal getSpentAmount();
    }
}
