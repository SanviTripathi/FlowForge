package com.flowforge.engine;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.MathContext;
import java.util.*;

/** Applies configured streaming row and schema transformations to upstream records. */
public final class CsvTransformHandler implements TaskHandler {
    private static final Set<String> STRING_OPS = Set.of("uppercase", "lowercase", "trim", "copy");
    private static final Set<String> ALL_OPS = Set.of(
            "uppercase", "lowercase", "trim", "copy",
            "rename", "select", "reorder", "default", "cast", "filter", "derive"
    );
    private static final Set<String> CAST_TYPES = Set.of("integer", "decimal", "boolean", "string");
    private static final Set<String> FILTER_OPS = Set.of(
            "equals", "notEquals", "contains", "notEmpty", "isEmpty", "gt", "gte", "lt", "lte"
    );

    @Override public String taskType() { return "transform"; }

    @Override public void validateConfig(Map<String, Object> config) {
        TaskHandler.rejectUnsupportedFields(config, Set.of("rules"), taskType());
        if (config.containsKey("query") || config.containsKey("command") || config.containsKey("handler")) {
            throw new IllegalArgumentException("Transform executes configured CSV rules only; SQL and scripts are unsupported");
        }
        if (config.containsKey("parameters")) throw new IllegalArgumentException("Transform only supports the rules configuration field");
        Object raw = config.get("rules");
        if (raw == null) return;
        if (!(raw instanceof List<?> rules)) throw new IllegalArgumentException("Transform rules must be an array");

        for (int i = 0; i < rules.size(); i++) {
            int idx = i + 1;
            if (!(rules.get(i) instanceof Map<?, ?> rule)) {
                throw new IllegalArgumentException("Transform rule " + idx + " must be an object");
            }
            Object rawOp = rule.get("operation");
            if (!(rawOp instanceof String op) || !ALL_OPS.contains(op)) {
                throw new IllegalArgumentException("Transform rule " + idx + " has unsupported operation");
            }
            Set<String> allowed = allowedFieldsFor(op);
            for (Object key : rule.keySet()) {
                if (!allowed.contains(Objects.toString(key))) {
                    throw new IllegalArgumentException("Transform rule " + idx + " has unsupported field: " + key);
                }
            }
            validateRule(idx, op, rule);
        }
    }

    private static Set<String> allowedFieldsFor(String op) {
        return switch (op) {
            case "uppercase", "lowercase", "trim", "copy", "rename" -> Set.of("operation", "column", "target");
            case "select", "reorder" -> Set.of("operation", "columns");
            case "default" -> Set.of("operation", "column", "value", "target");
            case "cast" -> Set.of("operation", "column", "dataType", "target");
            case "filter" -> Set.of("operation", "column", "operator", "value");
            case "derive" -> Set.of("operation", "target", "expression");
            default -> Set.of("operation");
        };
    }

    private static void validateRule(int idx, String op, Map<?, ?> rule) {
        if (STRING_OPS.contains(op)) {
            requireNonBlankString(rule.get("column"), "Transform rule " + idx + " requires a column");
            optionalNonBlankString(rule.get("target"), "Transform rule " + idx + " target must be a non-empty string");
            return;
        }
        switch (op) {
            case "rename" -> {
                requireNonBlankString(rule.get("column"), "Transform rule " + idx + " requires a column");
                requireNonBlankString(rule.get("target"), "Transform rule " + idx + " rename requires a non-empty target column");
            }
            case "select", "reorder" -> {
                Object rawCols = rule.get("columns");
                if (!(rawCols instanceof List<?> cols) || cols.isEmpty()) {
                    throw new IllegalArgumentException("Transform rule " + idx + " requires a non-empty columns array");
                }
                for (Object col : cols) {
                    if (!(col instanceof String s) || s.isBlank()) {
                        throw new IllegalArgumentException("Transform rule " + idx + " columns entries must be non-empty strings");
                    }
                }
            }
            case "default" -> {
                requireNonBlankString(rule.get("column"), "Transform rule " + idx + " requires a column");
                if (!rule.containsKey("value") || rule.get("value") == null) {
                    throw new IllegalArgumentException("Transform rule " + idx + " requires a default value");
                }
                optionalNonBlankString(rule.get("target"), "Transform rule " + idx + " target must be a non-empty string");
            }
            case "cast" -> {
                requireNonBlankString(rule.get("column"), "Transform rule " + idx + " requires a column");
                Object dt = rule.get("dataType");
                if (!(dt instanceof String s) || !CAST_TYPES.contains(s)) {
                    throw new IllegalArgumentException("Transform rule " + idx + " cast dataType must be one of integer, decimal, boolean, string");
                }
                optionalNonBlankString(rule.get("target"), "Transform rule " + idx + " target must be a non-empty string");
            }
            case "filter" -> {
                requireNonBlankString(rule.get("column"), "Transform rule " + idx + " requires a column");
                Object filterOp = rule.get("operator");
                if (!(filterOp instanceof String s) || !FILTER_OPS.contains(s)) {
                    throw new IllegalArgumentException("Transform rule " + idx + " filter operator is unsupported");
                }
                if (!Set.of("notEmpty", "isEmpty").contains(s) && !rule.containsKey("value")) {
                    throw new IllegalArgumentException("Transform rule " + idx + " filter requires a comparison value");
                }
                if (Set.of("gt", "gte", "lt", "lte").contains(s)) {
                    try {
                        new BigDecimal(Objects.toString(rule.get("value"), "").trim());
                    } catch (NumberFormatException e) {
                        throw new IllegalArgumentException("Transform rule " + idx + " numeric comparison requires a numeric value");
                    }
                }
            }
            case "derive" -> {
                requireNonBlankString(rule.get("target"), "Transform rule " + idx + " derive requires a target column");
                String expr = requireNonBlankString(rule.get("expression"), "Transform rule " + idx + " derive requires an expression");
                parseExpression(expr); // validates syntax upfront
            }
        }
    }

    private static String requireNonBlankString(Object value, String message) {
        if (!(value instanceof String s) || s.isBlank()) {
            throw new IllegalArgumentException(message);
        }
        return s;
    }

    private static void optionalNonBlankString(Object value, String message) {
        if (value != null && (!(value instanceof String s) || s.isBlank())) {
            throw new IllegalArgumentException(message);
        }
    }

    @Override public TaskOutput execute(TaskExecutionRequest request) throws Exception {
        TaskOutput upstream = request.requireSingleDependencyOutput();
        List<?> rawRules = request.getConfig().get("rules") instanceof List<?> configured ? configured : List.of();
        List<Map<?, ?>> rules = new ArrayList<>(rawRules.size());
        for (Object item : rawRules) rules.add((Map<?, ?>) item);

        // Compute resulting schema sequentially and validate all referenced columns upfront
        List<String> currentHeaders = new ArrayList<>(upstream.getHeaders());
        Map<Integer, ParsedExpr> parsedExpressions = new HashMap<>();

        for (int i = 0; i < rules.size(); i++) {
            Map<?, ?> rule = rules.get(i);
            String op = rule.get("operation").toString();
            switch (op) {
                case "uppercase", "lowercase", "trim", "copy", "default", "cast" -> {
                    String column = rule.get("column").toString();
                    requireColumn(currentHeaders, column);
                    String target = Objects.toString(rule.get("target"), column);
                    if (!currentHeaders.contains(target)) currentHeaders.add(target);
                }
                case "rename" -> {
                    String column = rule.get("column").toString();
                    String target = rule.get("target").toString();
                    requireColumn(currentHeaders, column);
                    if (!target.equals(column) && currentHeaders.contains(target)) {
                        throw new IllegalArgumentException("Cannot rename column '" + column + "' to existing column '" + target + "'");
                    }
                    int idx = currentHeaders.indexOf(column);
                    currentHeaders.set(idx, target);
                }
                case "select", "reorder" -> {
                    List<?> cols = (List<?>) rule.get("columns");
                    List<String> nextHeaders = new ArrayList<>(cols.size());
                    Set<String> seen = new HashSet<>();
                    for (Object colObj : cols) {
                        String col = colObj.toString();
                        requireColumn(currentHeaders, col);
                        if (seen.add(col)) nextHeaders.add(col);
                    }
                    currentHeaders = nextHeaders;
                }
                case "filter" -> {
                    String column = rule.get("column").toString();
                    requireColumn(currentHeaders, column);
                }
                case "derive" -> {
                    String target = rule.get("target").toString();
                    ParsedExpr expr = parseExpression(rule.get("expression").toString());
                    for (ExprArg arg : expr.args) {
                        if (!arg.isLiteral) requireColumn(currentHeaders, arg.value);
                    }
                    parsedExpressions.put(i, expr);
                    if (!currentHeaders.contains(target)) currentHeaders.add(target);
                }
            }
        }

        final long[] rowNum = {2};
        final long[] filteredOut = {0};

        try (TaskExecutionContext.RecordSink sink = request.getContext().openRecordSink(request.getTaskId(), currentHeaders)) {
            upstream.streamRecords(sourceRow -> {
                Map<String, String> record = new LinkedHashMap<>(sourceRow);
                boolean keep = true;
                for (int i = 0; i < rules.size(); i++) {
                    Map<?, ?> rule = rules.get(i);
                    String op = rule.get("operation").toString();
                    if (!applyRule(op, rule, record, parsedExpressions.get(i), rowNum[0])) {
                        keep = false;
                        break;
                    }
                }
                rowNum[0]++;
                if (keep) {
                    try {
                        sink.write(record);
                    } catch (IOException e) {
                        throw new UncheckedIOException(e);
                    }
                } else {
                    filteredOut[0]++;
                }
            });

            Map<String, Object> metrics = new LinkedHashMap<>(upstream.getMetrics());
            metrics.put("outputRows", TaskOutput.countMetric(sink.getRowCount()));
            if (filteredOut[0] > 0) metrics.put("filteredOutRows", TaskOutput.countMetric(filteredOut[0]));
            return sink.finish(
                    upstream.getRejectedRows(),
                    metrics,
                    null,
                    "Transformed " + sink.getRowCount() + " records" + (filteredOut[0] > 0 ? " (" + filteredOut[0] + " filtered out)" : "")
            );
        } catch (UncheckedIOException e) {
            throw e.getCause();
        }
    }

    private static void requireColumn(List<String> headers, String column) {
        if (!headers.contains(column)) {
            throw new IllegalArgumentException("Transform column not found: " + column);
        }
    }

    private static boolean applyRule(String op, Map<?, ?> rule, Map<String, String> record, ParsedExpr expr, long rowNum) {
        switch (op) {
            case "uppercase" -> {
                String col = rule.get("column").toString();
                String target = Objects.toString(rule.get("target"), col);
                record.put(target, Objects.toString(record.get(col), "").toUpperCase(Locale.ROOT));
                return true;
            }
            case "lowercase" -> {
                String col = rule.get("column").toString();
                String target = Objects.toString(rule.get("target"), col);
                record.put(target, Objects.toString(record.get(col), "").toLowerCase(Locale.ROOT));
                return true;
            }
            case "trim" -> {
                String col = rule.get("column").toString();
                String target = Objects.toString(rule.get("target"), col);
                record.put(target, Objects.toString(record.get(col), "").trim());
                return true;
            }
            case "copy" -> {
                String col = rule.get("column").toString();
                String target = Objects.toString(rule.get("target"), col);
                record.put(target, Objects.toString(record.get(col), ""));
                return true;
            }
            case "rename" -> {
                String col = rule.get("column").toString();
                String target = rule.get("target").toString();
                String val = record.remove(col);
                record.put(target, Objects.toString(val, ""));
                return true;
            }
            case "select", "reorder" -> {
                List<?> cols = (List<?>) rule.get("columns");
                Map<String, String> reordered = new LinkedHashMap<>(cols.size() * 2);
                for (Object c : cols) {
                    String col = c.toString();
                    reordered.put(col, Objects.toString(record.get(col), ""));
                }
                record.clear();
                record.putAll(reordered);
                return true;
            }
            case "default" -> {
                String col = rule.get("column").toString();
                String target = Objects.toString(rule.get("target"), col);
                String val = Objects.toString(record.get(col), "");
                record.put(target, val.trim().isEmpty() ? Objects.toString(rule.get("value"), "") : val);
                return true;
            }
            case "cast" -> {
                String col = rule.get("column").toString();
                String target = Objects.toString(rule.get("target"), col);
                String dataType = rule.get("dataType").toString();
                String val = Objects.toString(record.get(col), "").trim();
                record.put(target, castValue(val, dataType, col, rowNum));
                return true;
            }
            case "filter" -> {
                String col = rule.get("column").toString();
                String operator = rule.get("operator").toString();
                String actual = Objects.toString(record.get(col), "");
                String expected = Objects.toString(rule.get("value"), "");
                return matchesFilter(operator, actual, expected);
            }
            case "derive" -> {
                String target = rule.get("target").toString();
                record.put(target, evaluateExpression(expr, record, rowNum));
                return true;
            }
            default -> throw new IllegalArgumentException("Unsupported transform operation: " + op);
        }
    }

    private static String castValue(String val, String dataType, String col, long rowNum) {
        if (val.isEmpty()) {
            if ("string".equals(dataType)) return "";
            throw new IllegalArgumentException("Row " + rowNum + ": cannot cast empty value in column '" + col + "' to " + dataType);
        }
        try {
            return switch (dataType) {
                case "integer" -> new BigInteger(val).toString();
                case "decimal" -> new BigDecimal(val).stripTrailingZeros().toPlainString();
                case "boolean" -> {
                    String lower = val.toLowerCase(Locale.ROOT);
                    if (Set.of("true", "1", "yes").contains(lower)) yield "true";
                    if (Set.of("false", "0", "no").contains(lower)) yield "false";
                    throw new IllegalArgumentException("Row " + rowNum + ": cannot cast '" + val + "' in column '" + col + "' to boolean");
                }
                case "string" -> val;
                default -> throw new IllegalArgumentException("Unsupported cast type: " + dataType);
            };
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("Row " + rowNum + ": cannot cast '" + val + "' in column '" + col + "' to " + dataType);
        }
    }

    private static boolean matchesFilter(String operator, String actual, String expected) {
        return switch (operator) {
            case "equals" -> actual.equals(expected);
            case "notEquals" -> !actual.equals(expected);
            case "contains" -> actual.contains(expected);
            case "notEmpty" -> !actual.trim().isEmpty();
            case "isEmpty" -> actual.trim().isEmpty();
            case "gt", "gte", "lt", "lte" -> {
                try {
                    BigDecimal a = new BigDecimal(actual.trim());
                    BigDecimal b = new BigDecimal(expected.trim());
                    int cmp = a.compareTo(b);
                    yield switch (operator) {
                        case "gt" -> cmp > 0;
                        case "gte" -> cmp >= 0;
                        case "lt" -> cmp < 0;
                        case "lte" -> cmp <= 0;
                        default -> false;
                    };
                } catch (NumberFormatException ex) {
                    yield false;
                }
            }
            default -> false;
        };
    }

    private record ExprArg(boolean isLiteral, String value) {}
    private record ParsedExpr(String function, List<ExprArg> args) {}

    private static ParsedExpr parseExpression(String raw) {
        String trimmed = raw.trim();
        int open = trimmed.indexOf('(');
        int close = trimmed.lastIndexOf(')');
        if (open <= 0 || close != trimmed.length() - 1) {
            throw new IllegalArgumentException("Invalid derive expression '" + raw + "'. Use function(arg1, ...) syntax such as concat(first, ' ', last) or add(a, b).");
        }
        String fn = trimmed.substring(0, open).trim().toLowerCase(Locale.ROOT);
        if (!Set.of("concat", "coalesce", "add", "sub", "mul", "div", "upper", "lower", "trim", "length").contains(fn)) {
            throw new IllegalArgumentException("Unsupported derive function: " + fn);
        }
        String inside = trimmed.substring(open + 1, close);
        List<ExprArg> args = parseArgs(inside);
        if (args.isEmpty()) throw new IllegalArgumentException("Derive function '" + fn + "' requires at least one argument");
        if (Set.of("add", "sub", "mul", "div").contains(fn) && args.size() != 2) {
            throw new IllegalArgumentException("Arithmetic derive function '" + fn + "' requires exactly 2 arguments");
        }
        if (Set.of("upper", "lower", "trim", "length").contains(fn) && args.size() != 1) {
            throw new IllegalArgumentException("String derive function '" + fn + "' requires exactly 1 argument");
        }
        return new ParsedExpr(fn, args);
    }

    private static List<ExprArg> parseArgs(String inside) {
        List<ExprArg> args = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean inQuote = false;
        for (int i = 0; i < inside.length(); i++) {
            char c = inside.charAt(i);
            if (inQuote) {
                if (c == '\'' && i + 1 < inside.length() && inside.charAt(i + 1) == '\'') {
                    current.append('\'');
                    i++;
                } else if (c == '\'') {
                    inQuote = false;
                    args.add(new ExprArg(true, current.toString()));
                    current.setLength(0);
                    // skip trailing spaces until comma or end
                    while (i + 1 < inside.length() && Character.isWhitespace(inside.charAt(i + 1))) i++;
                    if (i + 1 < inside.length() && inside.charAt(i + 1) != ',') {
                        throw new IllegalArgumentException("Malformed expression argument near: " + inside.substring(i));
                    }
                    if (i + 1 < inside.length() && inside.charAt(i + 1) == ',') i++;
                } else {
                    current.append(c);
                }
            } else {
                if (c == '\'' && current.toString().trim().isEmpty()) {
                    current.setLength(0);
                    inQuote = true;
                } else if (c == ',') {
                    String col = current.toString().trim();
                    if (col.isEmpty()) throw new IllegalArgumentException("Empty argument in derive expression");
                    args.add(new ExprArg(false, col));
                    current.setLength(0);
                } else {
                    current.append(c);
                }
            }
        }
        if (inQuote) throw new IllegalArgumentException("Unterminated string literal in derive expression");
        String tail = current.toString().trim();
        if (!tail.isEmpty()) args.add(new ExprArg(false, tail));
        return args;
    }

    private static String evaluateExpression(ParsedExpr expr, Map<String, String> record, long rowNum) {
        List<String> values = new ArrayList<>(expr.args.size());
        for (ExprArg arg : expr.args) {
            values.add(arg.isLiteral ? arg.value : Objects.toString(record.get(arg.value), ""));
        }
        return switch (expr.function) {
            case "concat" -> String.join("", values);
            case "coalesce" -> {
                for (String v : values) if (!v.trim().isEmpty()) yield v;
                yield "";
            }
            case "upper" -> values.get(0).toUpperCase(Locale.ROOT);
            case "lower" -> values.get(0).toLowerCase(Locale.ROOT);
            case "trim" -> values.get(0).trim();
            case "length" -> Integer.toString(values.get(0).length());
            case "add", "sub", "mul", "div" -> {
                try {
                    BigDecimal a = new BigDecimal(values.get(0).trim());
                    BigDecimal b = new BigDecimal(values.get(1).trim());
                    BigDecimal res = switch (expr.function) {
                        case "add" -> a.add(b);
                        case "sub" -> a.subtract(b);
                        case "mul" -> a.multiply(b);
                        case "div" -> {
                            if (b.compareTo(BigDecimal.ZERO) == 0) {
                                throw new IllegalArgumentException("Row " + rowNum + ": division by zero in derive expression");
                            }
                            yield a.divide(b, MathContext.DECIMAL64);
                        }
                        default -> BigDecimal.ZERO;
                    };
                    yield res.stripTrailingZeros().toPlainString();
                } catch (NumberFormatException ex) {
                    throw new IllegalArgumentException("Row " + rowNum + ": non-numeric value in arithmetic derive expression ('" + values.get(0) + "', '" + values.get(1) + "')");
                }
            }
            default -> "";
        };
    }
}
