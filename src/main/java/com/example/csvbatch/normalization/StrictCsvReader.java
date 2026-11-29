package com.example.csvbatch.normalization;

import java.io.FilterReader;
import java.io.IOException;
import java.io.Reader;

/**
 * Checks the strict doubled-quote grammar and raw record bound before parser allocation.
 * Some CSV parsers accept an unterminated quoted field at EOF; this application does not.
 */
final class StrictCsvReader extends FilterReader {
    private enum State {START, UNQUOTED, QUOTED, AFTER_QUOTE}

    private State state = State.START;
    private final char delimiter;
    private final char quote;
    private final int maxRecordChars;
    private final boolean ignoreEmptyRecords;
    private int recordChars;
    private long completedRecords;
    private boolean currentRecordHasContent;
    private boolean carriageReturnSeen;
    private final char[] inputBuffer = new char[8192];
    private int inputPosition;
    private int inputLimit;
    private boolean endOfInput;

    StrictCsvReader(Reader reader, char delimiter, char quote, int maxRecordChars) {
        this(reader, delimiter, quote, maxRecordChars, true);
    }

    StrictCsvReader(Reader reader, char delimiter, char quote, int maxRecordChars,
                    boolean ignoreEmptyRecords) {
        super(reader);
        this.delimiter = delimiter;
        this.quote = quote;
        this.maxRecordChars = maxRecordChars;
        this.ignoreEmptyRecords = ignoreEmptyRecords;
    }

    @Override
    public int read() throws IOException {
        if (inputPosition == inputLimit) refill();
        if (endOfInput) return -1;
        int c = inputBuffer[inputPosition++];
        check(c);
        return c;
    }

    @Override
    public int read(char[] buffer, int offset, int length) throws IOException {
        if (length == 0) return 0;
        int count = 0;
        while (count < length) {
            if (inputPosition == inputLimit) {
                refill();
                if (endOfInput) break;
            }
            int available = Math.min(length - count, inputLimit - inputPosition);
            for (int i = 0; i < available; i++) {
                int c = inputBuffer[inputPosition++];
                check(c);
                buffer[offset + count++] = (char) c;
            }
        }
        return count == 0 ? -1 : count;
    }

    private void refill() throws IOException {
        if (endOfInput) return;
        inputPosition = 0;
        inputLimit = in.read(inputBuffer, 0, inputBuffer.length);
        if (inputLimit == -1) {
            endOfInput = true;
            check(-1);
            inputLimit = 0;
        }
    }

    long recordsSeen() {
        return completedRecords + (currentRecordHasContent ? 1 : 0);
    }

    long failedRecord() {
        return completedRecords + 1;
    }

    private void check(int c) throws IOException {
        if (c == -1) {
            if (state == State.QUOTED) throw new IOException("Unterminated quoted CSV field");
            return;
        }
        if (++recordChars > maxRecordChars) {
            throw new IOException("CSV record exceeds configured raw character limit " + maxRecordChars);
        }

        // Newlines inside a quoted field are data, not record terminators.
        if (state == State.QUOTED) {
            if (c == quote) state = State.AFTER_QUOTE;
            return;
        }
        if (carriageReturnSeen && c == '\n') {
            carriageReturnSeen = false;
            recordChars = 0;
            return;
        }
        carriageReturnSeen = false;
        if (c != '\r' && c != '\n') currentRecordHasContent = true;
        if (c == '\r' || c == '\n') {
            if (currentRecordHasContent || !ignoreEmptyRecords) completedRecords++;
            currentRecordHasContent = false;
            state = State.START;
            recordChars = 0;
            carriageReturnSeen = c == '\r';
            return;
        }
        if (state == State.AFTER_QUOTE && c == quote) {
            state = State.QUOTED;
            return;
        }
        if (c == delimiter) {
            state = State.START;
            return;
        }
        if (state == State.AFTER_QUOTE) throw new IOException("Unexpected character after closing CSV quote");
        if (c == quote) {
            if (state != State.START) throw new IOException("Unexpected quote inside unquoted CSV field");
            state = State.QUOTED;
        } else state = State.UNQUOTED;
    }
}
