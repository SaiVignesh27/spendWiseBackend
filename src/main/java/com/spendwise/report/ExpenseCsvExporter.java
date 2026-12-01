package com.spendwise.report;

import com.spendwise.expense.ExpenseRepository;
import com.spendwise.expense.ExpenseRepository.ExportRow;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.Iterator;
import java.util.UUID;
import java.util.stream.Stream;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class ExpenseCsvExporter {
    private static final String HEADER = "date,item,category,paymentMethod,transactionId,amount,notes\r\n";

    /** Exports above this many rows are refused, so one request cannot run for minutes or produce an unbounded file. */
    static final long MAX_EXPORT_ROWS = 50_000;

    private final ExpenseRepository expenses;

    public ExpenseCsvExporter(ExpenseRepository expenses) {
        this.expenses = expenses;
    }

    /** Called before any response header is written, so the refusal can still be a normal JSON error. */
    public void ensureWithinLimit(UUID userId) {
        if (expenses.countByUserId(userId) > MAX_EXPORT_ROWS) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Too many expenses to export at once (limit " + MAX_EXPORT_ROWS + ")");
        }
    }

    /** Writes rows as they are read, so memory does not grow with the user's history. */
    @Transactional(readOnly = true)
    public void write(UUID userId, OutputStream out) throws IOException {
        Writer writer = new BufferedWriter(new OutputStreamWriter(out, StandardCharsets.UTF_8));
        writer.write(HEADER);
        try (Stream<ExportRow> rows = expenses.streamExportRows(userId)) {
            Iterator<ExportRow> it = rows.iterator();
            while (it.hasNext()) {
                writeRow(writer, it.next());
            }
        }
        writer.flush();
    }

    private void writeRow(Writer writer, ExportRow row) throws IOException {
        writer.write(cell(row.getExpenseDateTime().toString()));
        writer.write(',');
        writer.write(cell(row.getItem()));
        writer.write(',');
        writer.write(cell(row.getCategory()));
        writer.write(',');
        writer.write(cell(row.getPaymentMethod()));
        writer.write(',');
        writer.write(cell(row.getTransactionId()));
        writer.write(',');
        writer.write(row.getAmount().toPlainString());
        writer.write(',');
        writer.write(cell(row.getNotes()));
        writer.write("\r\n");
    }

    /** Quotes a CSV cell and neutralises spreadsheet formulas by prefixing a quote. */
    static String cell(String value) {
        if (value == null) return "";
        String safe = value;
        if (!safe.isEmpty() && "=+-@\t\r".indexOf(safe.charAt(0)) >= 0) safe = "'" + safe;
        return "\"" + safe.replace("\"", "\"\"") + "\"";
    }
}
