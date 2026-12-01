package com.spendwise.salary;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Set;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class SalaryRequestValidationTest {
    private static ValidatorFactory factory;
    private static Validator validator;

    @BeforeAll
    static void setUp() {
        factory = Validation.buildDefaultValidatorFactory();
        validator = factory.getValidator();
    }

    @AfterAll
    static void tearDown() {
        factory.close();
    }

    @Test
    void rejectsTakeHomeGreaterThanGross() {
        Set<ConstraintViolation<SalaryController.SalaryRequest>> violations = validate(
                new SalaryController.SalaryRequest(new BigDecimal("50000.00"), new BigDecimal("50000.01"),
                        LocalDate.of(2026, 1, 1)));

        assertEquals(1, violations.size());
        ConstraintViolation<SalaryController.SalaryRequest> violation = violations.iterator().next();
        assertEquals("Take-home salary cannot be more than gross salary", violation.getMessage());
    }

    @Test
    void acceptsTakeHomeEqualToGross() {
        assertTrue(validate(new SalaryController.SalaryRequest(new BigDecimal("50000.00"),
                new BigDecimal("50000.00"), LocalDate.of(2026, 1, 1))).isEmpty());
    }

    @Test
    void acceptsZeroGrossAndZeroTakeHome() {
        assertTrue(validate(new SalaryController.SalaryRequest(BigDecimal.ZERO, BigDecimal.ZERO,
                LocalDate.of(2026, 1, 1))).isEmpty());
    }

    @Test
    void rejectsAmountWithMoreThanTwoDecimals() {
        Set<ConstraintViolation<SalaryController.SalaryRequest>> violations = validate(
                new SalaryController.SalaryRequest(new BigDecimal("50000.001"), new BigDecimal("42000.00"),
                        LocalDate.of(2026, 1, 1)));

        assertEquals(1, violations.size());
        assertEquals("grossSalary", violations.iterator().next().getPropertyPath().toString());
    }

    @Test
    void rejectsAmountWithMoreThanTenIntegerDigits() {
        Set<ConstraintViolation<SalaryController.SalaryRequest>> violations = validate(
                new SalaryController.SalaryRequest(new BigDecimal("10000000000.00"), new BigDecimal("1.00"),
                        LocalDate.of(2026, 1, 1)));

        assertEquals(1, violations.size());
        assertEquals("grossSalary", violations.iterator().next().getPropertyPath().toString());
    }

    private Set<ConstraintViolation<SalaryController.SalaryRequest>> validate(SalaryController.SalaryRequest request) {
        return validator.validate(request);
    }
}
