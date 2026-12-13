package com.flowforge.engine;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.*;
import java.util.regex.Pattern;

/** Configurable streaming row validation for arbitrary CSV schemas. */
public final class CsvValidateHandler implements TaskHandler {
    private static final int MAX_REJECTED_SAMPLE = 500;
    private static final Pattern EMAIL_PATTERN = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");
    private static final Set<String> SUPPORTED_OPS = Set.of(
            "required", "number", "integer", "positiveNumber",
            "min", "max", "minLength", "maxLength",
            "matches", "oneOf", "email", "date"
    );

    @Override public String taskType() { return "validate"; }

    @Override public void validateConfig(Map<String, Object> config) {
        TaskHandler.rejectUnsupportedFields(config, Set.of("rules", "onInvalidRow"), taskType());
        for (String key : List.of("handler", "command", "query", "parameters")) {
            if (config.containsKey(key)) {
                throw new IllegalArgumentException("Validate uses configured rules; scripts and external validators are not executed");
            }
        }
        if (config.containsKey("onInvalidRow")) {
            Object policy = config.get("onInvalidRow");
            if (!(policy instanceof String s) || !Set.of("reject", "fail").contains(s)) {
                throw new IllegalArgumentException("Validate onInvalidRow must be 'reject' or 'fail'");
            }
        }
        Object raw = config.get("rules");
        if (raw == null) return;
        if (!(raw instanceof List<?> rules)) throw new IllegalArgumentException("Validate rules must be an array");
        for (int i = 0; i < rules.size(); i++) {
            if (!(rules.get(i) instanceof Map<?, ?> rule)) throw new IllegalArgumentException("Validation rule " + (i + 1) + " must be an object");
            Object rawOperation = rule.get("operation"), rawColumn = rule.get("column");
            if (!(rawOperation instanceof String op)) throw new IllegalArgumentException("Validation rule " + (i + 1) + " requires a string operation");
            if (!(rawColumn instanceof String column) || column.isBlank()) throw new IllegalArgumentException("Validation rule " + (i + 1) + " requires a column");
            if (!SUPPORTED_OPS.contains(op)) {
                throw new IllegalArgumentException("Validation rule " + (i + 1) + " has unsupported operation: " + op);
            }
            Set<String> allowed = switch (op) {
                case "required", "number", "integer", "positiveNumber", "email", "date" -> Set.of("operation", "column");
                case "oneOf" -> Set.of("operation", "column", "values");
                default -> Set.of("operation", "column", "value");
            };
            for (Object key : rule.keySet()) {
                if (!allowed.contains(Objects.toString(key))) {
                    throw new IllegalArgumentException("Validation rule " + (i + 1) + " has unsupported field: " + key);
                }
            }
            if (Set.of("min", "max", "minLength", "maxLength", "matches").contains(op) && !rule.containsKey("value")) {
                throw new IllegalArgumentException("Validation rule " + (i + 1) + " requires a value");
            }
            if (Set.of("min", "max").contains(op)) {
                try { new BigDecimal(Objects.toString(rule.get("value"), "")); }
                catch (NumberFormatException ex) { throw new IllegalArgumentException("Validation rule " + (i + 1) + " requires a numeric value"); }
            }
            if (Set.of("minLength", "maxLength").contains(op)) {
                try {
                    int len = Integer.parseInt(Objects.toString(rule.get("value"), ""));
                    if (len < 0) throw new IllegalArgumentException("Validation rule " + (i + 1) + " requires a non-negative integer length");
                } catch (NumberFormatException ex) {
                    throw new IllegalArgumentException("Validation rule " + (i + 1) + " requires an integer value");
                }
            }
            if (op.equals("matches")) {
                if (!(rule.get("value") instanceof String pattern)) throw new IllegalArgumentException("Validation rule " + (i + 1) + " requires a string pattern");
                try { Pattern.compile(pattern); }
                catch (RuntimeException ex) { throw new IllegalArgumentException("Validation rule " + (i + 1) + " has an invalid regular expression"); }
            }
            if (op.equals("oneOf")) {
                if (!(rule.get("values") instanceof List<?> values)) throw new IllegalArgumentException("Validation rule " + (i + 1) + " requires a values array");
                if (values.stream().anyMatch(value -> !(value instanceof String))) throw new IllegalArgumentException("Validation rule " + (i + 1) + " values must be strings");
            }
        }
    }

    @Override public TaskOutput execute(TaskExecutionRequest request) throws Exception {
        TaskOutput upstream = request.requireSingleDependencyOutput();
        List<?> rules = request.getConfig().get("rules") instanceof List<?> configured ? configured : List.of();
        boolean failOnInvalid = "fail".equals(request.getConfig().get("onInvalidRow"));

        for (Object item : rules) {
            String column = ((Map<?, ?>) item).get("column").toString();
            if (!upstream.getHeaders().contains(column)) {
                throw new IllegalArgumentException("Validation column not found: " + column);
            }
        }

        List<Map<String, Object>> rejected = new ArrayList<>(upstream.getRejectedRows());
        final long[] rowNumber = {2};
        final long[] validCount = {0};
        final long[] newlyRejectedCount = {0};
        long priorRejected = upstream.getMetrics().get("rejectedRowCount") instanceof Number n
                ? n.longValue()
                : upstream.getRejectedRows().size();

        try (TaskExecutionContext.RecordSink sink = request.getContext().openRecordSink(request.getTaskId(), upstream.getHeaders())) {
            upstream.streamRecords(row -> {
                List<String> reasons = new ArrayList<>();
                for (Object item : rules) {
                    Map<?, ?> rule = (Map<?, ?>) item;
                    String column = rule.get("column").toString();
                    String operation = rule.get("operation").toString();
                    String value = Objects.toString(row.get(column), "");
                    String reason = validate(operation, column, value, rule);
                    if (reason != null) reasons.add(reason);
                }
                if (reasons.isEmpty()) {
                    validCount[0]++;
                    try {
                        sink.write(row);
                    } catch (IOException e) {
                        throw new UncheckedIOException(e);
                    }
                } else {
                    String joinedReasons = String.join("; ", reasons);
                    if (failOnInvalid) {
                        throw new IllegalStateException("Validation failed at row " + rowNumber[0] + ": " + joinedReasons);
                    }
                    newlyRejectedCount[0]++;
                    if (rejected.size() < MAX_REJECTED_SAMPLE) {
                        Map<String, Object> entry = new LinkedHashMap<>();
                        entry.put("rowNumber", rowNumber[0]);
                        entry.put("reason", joinedReasons);
                        entry.put("values", row);
                        rejected.add(entry);
                    }
                }
                rowNumber[0]++;
            });

            long totalRejected = priorRejected + newlyRejectedCount[0];
            Map<String, Object> metrics = new LinkedHashMap<>(upstream.getMetrics());
            metrics.put("validRows", TaskOutput.countMetric(validCount[0]));
            metrics.put("outputRows", TaskOutput.countMetric(validCount[0]));
            metrics.put("rejectedRowCount", TaskOutput.countMetric(totalRejected));
            return sink.finish(
                    rejected,
                    metrics,
                    null,
                    "Validated rows: " + validCount[0] + " valid, " + newlyRejectedCount[0] + " rejected"
            );
        } catch (UncheckedIOException e) {
            throw e.getCause();
        }
    }

    private String validate(String op, String column, String value, Map<?, ?> rule) {
        try {
            return switch (op) {
                case "required" -> value.trim().isEmpty() ? "'" + column + "' is required" : null;
                case "number" -> { new BigDecimal(value.trim()); yield null; }
                case "integer" -> { new BigInteger(value.trim()); yield null; }
                case "positiveNumber" -> new BigDecimal(value.trim()).signum() <= 0 ? "'" + column + "' must be greater than zero" : null;
                case "min" -> new BigDecimal(value.trim()).compareTo(new BigDecimal(rule.get("value").toString())) < 0
                        ? "'" + column + "' must be at least " + rule.get("value") : null;
                case "max" -> new BigDecimal(value.trim()).compareTo(new BigDecimal(rule.get("value").toString())) > 0
                        ? "'" + column + "' must be at most " + rule.get("value") : null;
                case "minLength" -> value.length() < Integer.parseInt(rule.get("value").toString())
                        ? "'" + column + "' must be at least " + rule.get("value") + " characters" : null;
                case "maxLength" -> value.length() > Integer.parseInt(rule.get("value").toString())
                        ? "'" + column + "' must be at most " + rule.get("value") + " characters" : null;
                case "matches" -> Pattern.matches(rule.get("value").toString(), value)
                        ? null : "'" + column + "' does not match the required pattern";
                case "oneOf" -> ((List<?>) rule.get("values")).contains(value)
                        ? null : "'" + column + "' must match an allowed value";
                case "email" -> EMAIL_PATTERN.matcher(value.trim()).matches()
                        ? null : "'" + column + "' must be a valid email address";
                case "date" -> { LocalDate.parse(value.trim()); yield null; }
                default -> null;
            };
        } catch (NumberFormatException | NullPointerException ex) {
            return "'" + column + "' must be a valid " + (op.equals("integer") ? "integer" : "number");
        } catch (DateTimeParseException ex) {
            return "'" + column + "' must be an ISO date (YYYY-MM-DD)";
        }
    }
}
