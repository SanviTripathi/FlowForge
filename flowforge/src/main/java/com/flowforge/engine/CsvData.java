package com.flowforge.engine;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.function.Consumer;

/** Streaming and RFC-4180 compliant CSV reader/writer for arbitrary schemas and large datasets. */
public final class CsvData {
    public static final int DEFAULT_MAX_CELL_CHARS = Integer.getInteger(
            "flowforge.csv.maxCellChars",
            envInt("FLOWFORGE_MAX_CELL_CHARS", 2_000_000)
    );

    private CsvData() {}

    public static List<Map<String, String>> parse(String csv) {
        return parseTable(csv, false).getRecords();
    }

    public static Table parseOutput(String csv) {
        return parseTable(csv, true);
    }

    private static Table parseTable(String csv, boolean allowHeaderOnly) {
        if (csv == null || csv.isBlank()) {
            throw new IllegalArgumentException("CSV input is required and cannot be empty");
        }
        List<Map<String, String>> result = new ArrayList<>();
        try {
            List<String> headers = streamParse(new StringReader(csv), allowHeaderOnly, DEFAULT_MAX_CELL_CHARS, result::add);
            return new Table(headers, result);
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to read CSV input", e);
        }
    }

    public static List<String> streamParse(
            Reader rawReader,
            boolean allowHeaderOnly,
            int maxCellChars,
            Consumer<Map<String, String>> rowConsumer
    ) throws IOException {
        return streamParse(rawReader, allowHeaderOnly, maxCellChars, h -> {}, rowConsumer);
    }

    /**
     * Streams a CSV character stream row-by-row with bounded cell memory, notifying headerConsumer
     * immediately once the header row is parsed.
     */
    public static List<String> streamParse(
            Reader rawReader,
            boolean allowHeaderOnly,
            int maxCellChars,
            Consumer<List<String>> headerConsumer,
            Consumer<Map<String, String>> rowConsumer
    ) throws IOException {
        Objects.requireNonNull(rawReader, "reader");
        Objects.requireNonNull(headerConsumer, "headerConsumer");
        Objects.requireNonNull(rowConsumer, "rowConsumer");
        BufferedReader reader = rawReader instanceof BufferedReader br ? br : new BufferedReader(rawReader, 16 * 1024);

        List<String> headers = null;
        List<String> currentRow = new ArrayList<>();
        StringBuilder cell = new StringBuilder(64);
        boolean quoted = false;
        boolean afterQuote = false;
        boolean sawBomCheck = false;
        boolean anyChar = false;
        long dataRowCount = 0;

        int ch;
        while ((ch = reader.read()) != -1) {
            char c = (char) ch;
            if (!sawBomCheck) {
                sawBomCheck = true;
                if (c == '\uFEFF') {
                    continue;
                }
            }
            anyChar = true;

            if (quoted) {
                if (c == '"') {
                    reader.mark(1);
                    int next = reader.read();
                    if (next == '"') {
                        appendCellChar(cell, '"', maxCellChars);
                    } else {
                        if (next != -1) reader.reset();
                        quoted = false;
                        afterQuote = true;
                    }
                } else {
                    appendCellChar(cell, c, maxCellChars);
                }
                continue;
            }

            if (afterQuote && c != ',' && c != '\n' && c != '\r') {
                throw new IllegalArgumentException("Malformed CSV: unexpected character after a quoted field");
            }

            if (c == '"') {
                if (cell.length() != 0) {
                    throw new IllegalArgumentException("Malformed CSV: quote inside an unquoted field");
                }
                quoted = true;
            } else if (c == ',') {
                currentRow.add(cell.toString());
                cell.setLength(0);
                afterQuote = false;
            } else if (c == '\n' || c == '\r') {
                if (c == '\r') {
                    reader.mark(1);
                    int next = reader.read();
                    if (next != '\n' && next != -1) {
                        reader.reset();
                    }
                }
                currentRow.add(cell.toString());
                cell.setLength(0);
                afterQuote = false;
                if (!(currentRow.size() == 1 && currentRow.get(0).isEmpty())) {
                    if (headers == null) {
                        headers = validateHeaders(currentRow);
                        headerConsumer.accept(headers);
                    } else {
                        dataRowCount++;
                        rowConsumer.accept(buildRecord(headers, currentRow, dataRowCount + 1));
                    }
                }
                currentRow.clear();
            } else {
                appendCellChar(cell, c, maxCellChars);
            }
        }

        if (!anyChar) {
            throw new IllegalArgumentException("CSV input is required and cannot be empty");
        }
        if (quoted) {
            throw new IllegalArgumentException("Malformed CSV: unterminated quoted field");
        }
        if (cell.length() > 0 || !currentRow.isEmpty() || afterQuote) {
            currentRow.add(cell.toString());
            if (!(currentRow.size() == 1 && currentRow.get(0).isEmpty())) {
                if (headers == null) {
                    headers = validateHeaders(currentRow);
                    headerConsumer.accept(headers);
                } else {
                    dataRowCount++;
                    rowConsumer.accept(buildRecord(headers, currentRow, dataRowCount + 1));
                }
            }
        }

        if (headers == null) {
            throw new IllegalArgumentException("CSV input is required and cannot be empty");
        }
        if (dataRowCount == 0 && !allowHeaderOnly) {
            throw new IllegalArgumentException("CSV must contain a header and at least one data row");
        }
        return headers;
    }

    /** Reads a bounded preview from a CSV file while still counting total records cleanly. */
    public static PreviewTable readPreview(Path file, int maxRows) throws IOException {
        int effectiveMax = Math.max(1, maxRows);
        List<Map<String, String>> previewRows = new ArrayList<>(Math.min(effectiveMax, 256));
        final long[] total = {0};
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            List<String> headers = streamParse(reader, true, DEFAULT_MAX_CELL_CHARS, row -> {
                total[0]++;
                if (previewRows.size() < effectiveMax) {
                    previewRows.add(row);
                }
            });
            return new PreviewTable(headers, previewRows, total[0], total[0] > effectiveMax);
        }
    }

    private static void appendCellChar(StringBuilder cell, char c, int maxCellChars) {
        if (cell.length() >= maxCellChars) {
            throw new IllegalArgumentException("CSV cell exceeds maximum allowed length of " + maxCellChars + " characters");
        }
        cell.append(c);
    }

    private static List<String> validateHeaders(List<String> rawHeaders) {
        List<String> headers = new ArrayList<>(rawHeaders.size());
        Set<String> unique = new HashSet<>();
        for (String h : rawHeaders) {
            String trimmed = h.trim();
            if (trimmed.isEmpty()) {
                throw new IllegalArgumentException("CSV headers cannot be empty");
            }
            if (!unique.add(trimmed)) {
                throw new IllegalArgumentException("Duplicate CSV column: " + trimmed);
            }
            headers.add(trimmed);
        }
        return Collections.unmodifiableList(headers);
    }

    private static Map<String, String> buildRecord(List<String> headers, List<String> values, long lineNumber) {
        if (values.size() != headers.size()) {
            throw new IllegalArgumentException("Malformed CSV at row " + lineNumber + ": expected " + headers.size() + " columns, found " + values.size());
        }
        Map<String, String> item = new LinkedHashMap<>(headers.size() * 2);
        for (int i = 0; i < headers.size(); i++) {
            item.put(headers.get(i), values.get(i));
        }
        return item;
    }

    public static final class Table {
        private final List<String> headers;
        private final List<Map<String, String>> records;
        private Table(List<String> headers, List<Map<String, String>> records) {
            this.headers = List.copyOf(headers);
            this.records = List.copyOf(records);
        }
        public List<String> getHeaders() { return headers; }
        public List<Map<String, String>> getRecords() { return records; }
    }

    public static final class PreviewTable {
        private final List<String> headers;
        private final List<Map<String, String>> rows;
        private final long totalRowCount;
        private final boolean truncated;

        public PreviewTable(List<String> headers, List<Map<String, String>> rows, long totalRowCount, boolean truncated) {
            this.headers = headers;
            this.rows = rows;
            this.totalRowCount = totalRowCount;
            this.truncated = truncated;
        }
        public List<String> getHeaders() { return headers; }
        public List<Map<String, String>> getRows() { return rows; }
        public long getTotalRowCount() { return totalRowCount; }
        public boolean isTruncated() { return truncated; }
    }

    public static String write(List<Map<String, String>> rows) {
        if (rows.isEmpty()) throw new IllegalArgumentException("No records to load");
        return write(new ArrayList<>(rows.get(0).keySet()), rows);
    }

    public static String write(List<String> headers, List<Map<String, String>> rows) {
        StringBuilder out = new StringBuilder();
        try {
            writeHeader(out, headers);
            for (Map<String, String> row : rows) {
                writeRecord(out, headers, row);
            }
        } catch (IOException ignored) {
            // StringBuilder never throws IOException
        }
        return out.toString();
    }

    public static void writeHeader(Appendable out, List<String> headers) throws IOException {
        for (int i = 0; i < headers.size(); i++) {
            if (i > 0) out.append(',');
            appendEscaped(out, headers.get(i));
        }
        out.append("\r\n");
    }

    public static void writeRecord(Appendable out, List<String> headers, Map<String, String> row) throws IOException {
        for (int i = 0; i < headers.size(); i++) {
            if (i > 0) out.append(',');
            appendEscaped(out, row.getOrDefault(headers.get(i), ""));
        }
        out.append("\r\n");
    }

    private static void appendEscaped(Appendable out, String value) throws IOException {
        String v = Objects.toString(value, "");
        boolean quoted = false;
        for (int i = 0; i < v.length(); i++) {
            char c = v.charAt(i);
            if (c == ',' || c == '"' || c == '\r' || c == '\n') {
                quoted = true;
                break;
            }
        }
        if (!quoted) {
            out.append(v);
            return;
        }
        out.append('"');
        for (int i = 0; i < v.length(); i++) {
            char c = v.charAt(i);
            if (c == '"') {
                out.append("\"\"");
            } else {
                out.append(c);
            }
        }
        out.append('"');
    }

    private static int envInt(String name, int fallback) {
        String raw = System.getenv(name);
        if (raw == null || raw.isBlank()) return fallback;
        try { return Integer.parseInt(raw.trim()); } catch (NumberFormatException ignored) { return fallback; }
    }
}
