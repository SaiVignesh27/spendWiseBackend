package com.spendwise.report;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class ExpenseCsvExporterTest {
    @Test
    void neutralisesFormulaPrefixesAndEscapesQuotes() {
        assertEquals("\"'=HYPERLINK(\"\"x\"\")\"", ExpenseCsvExporter.cell("=HYPERLINK(\"x\")"));
    }

    @Test
    void quotesPlainValuesAndTreatsNullAsEmpty() {
        assertEquals("\"Groceries\"", ExpenseCsvExporter.cell("Groceries"));
        assertEquals("", ExpenseCsvExporter.cell(null));
    }
}
