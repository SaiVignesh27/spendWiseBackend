package com.spendwise.report;

import com.spendwise.security.UserPrincipal;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/users/me/reports")
public class ReportController {
    private final ExpenseCsvExporter csvExporter;

    public ReportController(ExpenseCsvExporter csvExporter) {
        this.csvExporter = csvExporter;
    }

    @GetMapping(value = "/expenses.csv", produces = "text/csv")
    void exportExpenses(@AuthenticationPrincipal UserPrincipal principal, HttpServletResponse response)
            throws IOException {
        csvExporter.ensureWithinLimit(principal.id());
        response.setHeader(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"spendwise-expenses.csv\"");
        response.setContentType(new MediaType("text", "csv", StandardCharsets.UTF_8).toString());
        csvExporter.write(principal.id(), response.getOutputStream());
    }
}
