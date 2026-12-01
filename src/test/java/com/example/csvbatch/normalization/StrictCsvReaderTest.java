package com.example.csvbatch.normalization;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.StringReader;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class StrictCsvReaderTest {

    @Test
    void namesOversizedRecordAfterHeader() {
        IOException error = assertThrows(IOException.class, () -> readAll("header\n12345678901", 10));

        assertEquals("CSV record 2 exceeds configured raw character limit of 10", error.getMessage());
    }

    @Test
    void countsCompleteMultilineQuotedRecord() {
        IOException error = assertThrows(IOException.class, () -> readAll("\"a\n123456789\"", 10));

        assertEquals("CSV record 1 exceeds configured raw character limit of 10", error.getMessage());
    }

    @Test
    void treatsCrLfAsOneRecordBoundary() {
        IOException error = assertThrows(IOException.class, () -> readAll("header\r\n12345678901", 10));

        assertEquals("CSV record 2 exceeds configured raw character limit of 10", error.getMessage());
    }

    private static void readAll(String csv, int maxRecordChars) throws IOException {
        try (StrictCsvReader reader = new StrictCsvReader(new StringReader(csv), ',', '"', maxRecordChars)) {
            while (reader.read() != -1) {
                // consume the complete input
            }
        }
    }
}
