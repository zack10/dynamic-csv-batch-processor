package com.example.csvbatch.normalization;

import com.example.csvbatch.AppProperties;
import com.example.csvbatch.blueprint.Blueprint;
import de.siegmar.fastcsv.reader.CloseableIterator;
import de.siegmar.fastcsv.reader.CsvReader;
import de.siegmar.fastcsv.reader.CsvRecord;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PushbackReader;
import java.io.Reader;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * No background prefetch. Per-field, column, and record limits are checked after each record is read.
 */
public final class BoundedCsv implements AutoCloseable {
    private final CsvReader<CsvRecord> parser;
    private final CloseableIterator<CsvRecord> records;
    private final Reader reader;
    private final StrictCsvReader strictReader;
    private final int maxColumns;
    private final int maxFieldChars;
    private final int maxRecordChars;
    private long recordsReturned;
    private long failureRecord;
    private boolean limitFailure;

    public BoundedCsv(Path path, Blueprint.Input format, AppProperties limits) throws IOException {
        var decoder = Charset.forName(format.encoding())
                .newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT);
        var input = new PushbackReader(new InputStreamReader(Files.newInputStream(path), decoder), 1);
        maxColumns = limits.maxColumns();
        maxFieldChars = limits.maxFieldChars();
        maxRecordChars = limits.maxRecordChars();
        try {
            int first = input.read();
            if (first != -1 && first != '\uFEFF') {
                input.unread(first);
            }
            strictReader = new StrictCsvReader(input, format.delimiter().charAt(0), format.quote().charAt(0),
                limits.maxRecordChars(), format.ignoreEmptyRecords());
            reader = strictReader;
            parser = CsvReader.builder()
                    .fieldSeparator(format.delimiter().charAt(0))
                    .quoteCharacter(format.quote().charAt(0))
                    .skipEmptyLines(format.ignoreEmptyRecords())
                    .allowExtraFields(true)
                    .allowMissingFields(true)
                    .allowExtraCharsAfterClosingQuote(false)
                    .allowUnclosedQuote(false)
                    .detectBomHeader(false)
                    .ofCsvRecord(reader);
            records = parser.iterator();
        } catch (IOException | RuntimeException ex) {
            try {
                input.close();
            } catch (IOException close) {
                ex.addSuppressed(close);
            }
            throw ex;
        }
    }

    public String[] next() {
        try {
            if (!records.hasNext()) return null;
            CsvRecord record = records.next();
            String[] row = record.getFields().toArray(String[]::new);
            if (row.length > maxColumns) {
                limitFailure = true;
                throw new IllegalArgumentException("Record has " + row.length
                        + " columns; maximum is " + maxColumns);
            }
            long size = 0;
            for (String field : row) {
                if (field.length() > maxFieldChars) {
                    limitFailure = true;
                    throw new IllegalArgumentException("Field is too large (maximum is "
                            + maxFieldChars + " characters)");
                }
                size += field.length();
            }
            if (size > maxRecordChars) {
                limitFailure = true;
                throw new IllegalArgumentException("Logical record exceeds configured character limit " + maxRecordChars);
            }
            recordsReturned++;
            return row;
        } catch (RuntimeException ex) {
            failureRecord = hasIoCause(ex) ? strictReader.failedRecord() : recordsReturned + 1;
            String message = syntaxMessage(ex);
            if (!message.contains("source record")) {
                message += " (source record " + failureRecord + ")";
            }
            throw new IllegalArgumentException(message, ex);
        }
    }

    long failureRecord() {
        return failureRecord == 0 ? recordsReturned + 1 : failureRecord;
    }

    boolean isLimitFailure() {
        return limitFailure;
    }

    long recordsSeen() {
        return strictReader.recordsSeen();
    }

    static boolean hasIoCause(Throwable failure) {
        Throwable current = failure;
        while (current != null) {
            if (current instanceof IOException) return true;
            current = current.getCause();
        }
        return false;
    }

    static String syntaxMessage(Throwable failure) {
        Throwable current = failure;
        String message = failure.getMessage();
        while (current != null) {
            if (current.getMessage() != null
                    && (current instanceof IOException || current.getClass().getName().contains("TextParsingException"))) {
                message = current.getMessage();
            }
            current = current.getCause();
        }
        return message == null ? failure.toString() : message;
    }

    @Override
    public void close() throws IOException {
        try {
            parser.close();
        } finally {
            reader.close();
        }
    }
}
