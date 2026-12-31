package com.vekivo.user;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.time.Instant;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface UserRepository extends JpaRepository<User, UUID> {
    Optional<User> findByEmailIgnoreCase(String email);
    boolean existsByEmailIgnoreCase(String email);
    boolean existsByEmailIgnoreCaseAndIdNot(String email, UUID id);
    List<User> findAllByOrderByCreatedAtDesc();
    long countByCreatedAtGreaterThanEqualAndCreatedAtLessThan(Instant from, Instant to);

    /** {@code search} is a lowercase LIKE pattern from ExpenseService.likePattern; a null filter matches all. */
    String FILTER = " where (:search is null or lower(u.fullName) like :search escape '!'"
            + " or lower(u.email) like :search escape '!')"
            + " and (:status is null or u.status = :status)"
            + " and (:role is null or u.role = :role)";

    @Query("select u from User u" + FILTER)
    List<User> search(@Param("search") String search, @Param("status") String status,
                      @Param("role") String role, Pageable page);

    @Query("select count(u) from User u" + FILTER)
    long countMatching(@Param("search") String search, @Param("status") String status, @Param("role") String role);
}
