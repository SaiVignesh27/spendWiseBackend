package com.vekivo.expense;

import java.time.Instant;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.QueryHints;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.QueryHint;

public interface ExpenseRepository extends JpaRepository<Expense, UUID> {
    List<Expense> findTop10ByUserIdOrderByExpenseDateTimeDesc(UUID userId);
    List<Expense> findTop20ByUserIdOrderByExpenseDateTimeDesc(UUID userId);
    @EntityGraph(attributePaths = "user")
    List<Expense> findTop10ByOrderByExpenseDateTimeDesc();
    Optional<Expense> findByIdAndUserId(UUID id, UUID userId);

    /** Projection rows for CSV export. Must run inside a transaction; projections keep rows out of the persistence context. */
    @QueryHints(@QueryHint(name = "org.hibernate.fetchSize", value = "500"))
    @Query("""
        select e.expenseDateTime as expenseDateTime, e.item as item, e.category as category,
               e.paymentMethod as paymentMethod, e.transactionId as transactionId,
               e.amount as amount, e.notes as notes
        from Expense e
        where e.user.id = :userId
        order by e.expenseDateTime desc
        """)
    Stream<ExportRow> streamExportRows(@Param("userId") UUID userId);

    /**
     * Newest rows first; the Pageable caps the result. Null filters match everything;
     * {@code search} is a lowercase LIKE pattern built by ExpenseService.likePattern.
     */
    @Query("""
        select e from Expense e
        where e.user.id = :userId
          and e.expenseDateTime >= :from
          and e.expenseDateTime < :to
          and (:category is null or e.category = :category)
          and (:search is null or lower(e.item) like :search escape '!'
               or lower(e.category) like :search escape '!'
               or lower(e.paymentPlatform) like :search escape '!')
          and (:paymentMethod is null or e.paymentMethod = :paymentMethod)
          and (:paymentPlatform is null or e.paymentPlatform = :paymentPlatform)
        order by e.expenseDateTime desc, e.id desc
        """)
    List<Expense> findFiltered(@Param("userId") UUID userId, @Param("from") Instant from,
                               @Param("to") Instant to, @Param("category") String category,
                               @Param("search") String search,
                               @Param("paymentMethod") String paymentMethod,
                               @Param("paymentPlatform") String paymentPlatform, Pageable pageable);

    /** Totals over the same filters as findFiltered. */
    @Query("""
        select new com.vekivo.expense.ExpenseSummary(coalesce(sum(e.amount), 0), count(e)) from Expense e
        where e.user.id = :userId
          and e.expenseDateTime >= :from
          and e.expenseDateTime < :to
          and (:category is null or e.category = :category)
          and (:search is null or lower(e.item) like :search escape '!'
               or lower(e.category) like :search escape '!'
               or lower(e.paymentPlatform) like :search escape '!')
          and (:paymentMethod is null or e.paymentMethod = :paymentMethod)
          and (:paymentPlatform is null or e.paymentPlatform = :paymentPlatform)
        """)
    ExpenseSummary summarize(@Param("userId") UUID userId, @Param("from") Instant from,
                             @Param("to") Instant to, @Param("category") String category,
                             @Param("search") String search,
                             @Param("paymentMethod") String paymentMethod,
                             @Param("paymentPlatform") String paymentPlatform);

    long countByUserId(UUID userId);

    @Query("select coalesce(sum(e.amount), 0) from Expense e where e.user.id = :userId and e.expenseDateTime >= :from and e.expenseDateTime < :to")
    java.math.BigDecimal sumByUserAndDateRange(@Param("userId") UUID userId,
                                               @Param("from") Instant from, @Param("to") Instant to);

    /** One round trip for a user's monthly totals (replaces one query per month). Months are "yyyy-MM" in Asia/Kolkata, the same zone as AppZone. */
    @Query(value = """
        select to_char(e.expense_datetime at time zone 'Asia/Kolkata', 'YYYY-MM') as month,
               coalesce(sum(e.amount), 0) as amount
        from expenses e
        where e.user_id = :userId
          and e.expense_datetime >= :from and e.expense_datetime < :to
          and (cast(:paymentMethod as text) is null or e.payment_method = :paymentMethod)
          and (cast(:paymentPlatform as text) is null or e.payment_platform = :paymentPlatform)
        group by 1
        """, nativeQuery = true)
    List<MonthTotal> sumMonthlyByUserFiltered(@Param("userId") UUID userId,
                                              @Param("from") Instant from,
                                              @Param("to") Instant to,
                                              @Param("paymentMethod") String paymentMethod,
                                              @Param("paymentPlatform") String paymentPlatform);

    /** Platform-wide monthly totals in one round trip. Months are "yyyy-MM" in Asia/Kolkata, the same zone as AppZone. */
    @Query(value = """
        select to_char(e.expense_datetime at time zone 'Asia/Kolkata', 'YYYY-MM') as month,
               coalesce(sum(e.amount), 0) as amount
        from expenses e
        where e.expense_datetime >= :from and e.expense_datetime < :to
        group by 1
        """, nativeQuery = true)
    List<MonthTotal> sumMonthlyAll(@Param("from") Instant from, @Param("to") Instant to);

    @Query("""
        select coalesce(sum(e.amount), 0) from Expense e
        where e.user.id = :userId and e.category = :category
          and e.expenseDateTime >= :from and e.expenseDateTime < :to
        """)
    BigDecimal sumByUserAndCategoryAndDateRange(@Param("userId") UUID userId,
                                                @Param("category") String category,
                                                @Param("from") Instant from,
                                                @Param("to") Instant to);

    @Query("select count(distinct e.user.id) from Expense e where e.expenseDateTime >= :from")
    long countUsersWithExpensesSince(@Param("from") Instant from);

    @Query("""
        select e.user.id as userId, e.user.fullName as fullName, e.user.email as email, sum(e.amount) as amount
        from Expense e
        where e.expenseDateTime >= :from and e.expenseDateTime < :to
        group by e.user.id, e.user.fullName, e.user.email
        order by sum(e.amount) desc
        """)
    List<TopSpender> findTopSpenders(@Param("from") Instant from, @Param("to") Instant to,
                                     Pageable pageable);

    @Query("""
        select e.category as category, sum(e.amount) as amount
        from Expense e
        where e.expenseDateTime >= :from and e.expenseDateTime < :to
        group by e.category
        order by e.category
        """)
    List<CategoryTotal> sumAllByCategoryAndDateRange(@Param("from") Instant from, @Param("to") Instant to);

    @Query("""
        select e.category as category, sum(e.amount) as amount
        from Expense e
        where e.user.id = :userId
          and e.expenseDateTime >= :from and e.expenseDateTime < :to
        group by e.category
        order by e.category
        """)
    List<CategoryTotal> sumByUserAndCategoryAndDateRange(@Param("userId") UUID userId,
                                                         @Param("from") Instant from,
                                                         @Param("to") Instant to);

    @Query("""
        select e.category as category, sum(e.amount) as amount
        from Expense e
        where e.user.id = :userId and e.expenseDateTime >= :from and e.expenseDateTime < :to
          and (:paymentMethod is null or e.paymentMethod = :paymentMethod)
          and (:paymentPlatform is null or e.paymentPlatform = :paymentPlatform)
        group by e.category
        order by e.category
        """)
    List<CategoryTotal> sumByUserAndCategoryAndDateRangeFiltered(
            @Param("userId") UUID userId, @Param("from") Instant from, @Param("to") Instant to,
            @Param("paymentMethod") String paymentMethod, @Param("paymentPlatform") String paymentPlatform);


    interface ExportRow {
        Instant getExpenseDateTime();
        String getItem();
        String getCategory();
        String getPaymentMethod();
        String getTransactionId();
        BigDecimal getAmount();
        String getNotes();
    }

    interface CategoryTotal {
        String getCategory();
        BigDecimal getAmount();
    }

    interface MonthTotal {
        String getMonth();
        BigDecimal getAmount();
    }

    interface TopSpender {
        UUID getUserId();
        String getFullName();
        String getEmail();
        BigDecimal getAmount();
    }
}
