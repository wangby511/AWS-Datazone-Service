package com.example.utils;

import com.example.model.Asset;
import com.example.model.AssetFilter.AssetFilterConfiguration;
import com.example.model.AssetFilter.ColumnFilterConfiguration;
import com.example.model.AssetFilter.ColumnOnlyExpression;
import com.example.model.AssetFilter.ComparisonExpression;
import com.example.model.AssetFilter.ListComparisonExpression;
import com.example.model.AssetFilter.RowFilter;
import com.example.model.AssetFilter.RowFilterConfiguration;
import com.example.model.AssetFilter.RowFilterExpression;
import com.example.model.FormOutput;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Validates AWS DataZone {@link AssetFilterConfiguration} union constraints (columnConfiguration vs rowConfiguration),
 * verifies referenced columns against Asset schema metadata when present, and computes {@code effectiveColumnNames}
 * and SQL-formatted {@code effectiveRowFilter}.
 */
public class AssetFilterValidator {

    private AssetFilterValidator() {}

    public record FilterEvaluation(
            List<String> effectiveColumnNames,
            String effectiveRowFilter) {}

    /**
     * Validates {@code config} against {@code asset} schema (if available) and returns computed effective fields.
     * Throws {@link IllegalArgumentException} on any validation failure.
     */
    public static FilterEvaluation validateAndEvaluate(
            AssetFilterConfiguration config,
            Asset asset,
            ObjectMapper mapper) {
        if (config == null) {
            throw new IllegalArgumentException("Missing configuration.");
        }
        boolean hasColumn = config.getColumnConfiguration() != null;
        boolean hasRow = config.getRowConfiguration() != null;
        if (hasColumn == hasRow) {
            throw new IllegalArgumentException(
                    "AssetFilter configuration must specify exactly one of columnConfiguration or rowConfiguration.");
        }

        Set<String> assetColumns = extractKnownAssetColumns(asset, mapper);

        if (hasColumn) {
            ColumnFilterConfiguration colCfg = config.getColumnConfiguration();
            if (colCfg.getIncludedColumnNames() == null || colCfg.getIncludedColumnNames().isEmpty()) {
                throw new IllegalArgumentException(
                        "columnConfiguration.includedColumnNames must contain at least one column name.");
            }
            Set<String> deduped = new LinkedHashSet<>();
            for (String col : colCfg.getIncludedColumnNames()) {
                if (col == null || col.isBlank()) {
                    throw new IllegalArgumentException("includedColumnNames cannot contain blank column names.");
                }
                String trimmed = col.trim();
                if (!deduped.add(trimmed)) {
                    throw new IllegalArgumentException("Duplicate column '" + trimmed + "' in includedColumnNames.");
                }
                if (!assetColumns.isEmpty() && !assetColumns.contains(trimmed)) {
                    throw new IllegalArgumentException(
                            "Column '" + trimmed + "' does not exist in asset schema " + assetColumns + ".");
                }
            }
            return new FilterEvaluation(new ArrayList<>(deduped), null);
        } else {
            RowFilterConfiguration rowCfg = config.getRowConfiguration();
            if (rowCfg.getRowFilter() == null) {
                throw new IllegalArgumentException("rowConfiguration.rowFilter is required.");
            }
            String effectiveSql = evaluateRowFilter(rowCfg.getRowFilter(), assetColumns);
            return new FilterEvaluation(null, effectiveSql);
        }
    }

    private static String evaluateRowFilter(RowFilter filter, Set<String> assetColumns) {
        if (filter == null) {
            throw new IllegalArgumentException("RowFilter node cannot be null.");
        }
        int setCount = (filter.getExpression() != null ? 1 : 0)
                + (filter.getAnd() != null ? 1 : 0)
                + (filter.getOr() != null ? 1 : 0);
        if (setCount != 1) {
            throw new IllegalArgumentException(
                    "RowFilter must specify exactly one of 'expression', 'and', or 'or'.");
        }

        if (filter.getExpression() != null) {
            return evaluateExpression(filter.getExpression(), assetColumns);
        }
        if (filter.getAnd() != null) {
            if (filter.getAnd().isEmpty()) {
                throw new IllegalArgumentException("RowFilter 'and' clause must contain at least one sub-filter.");
            }
            return "(" + filter.getAnd().stream()
                    .map(f -> evaluateRowFilter(f, assetColumns))
                    .collect(Collectors.joining(" AND ")) + ")";
        }
        if (filter.getOr().isEmpty()) {
            throw new IllegalArgumentException("RowFilter 'or' clause must contain at least one sub-filter.");
        }
        return "(" + filter.getOr().stream()
                .map(f -> evaluateRowFilter(f, assetColumns))
                .collect(Collectors.joining(" OR ")) + ")";
    }

    private static String evaluateExpression(RowFilterExpression expr, Set<String> assetColumns) {
        List<String> clauses = new ArrayList<>();
        if (expr.getEqualTo() != null) {
            clauses.add(evalComparison(expr.getEqualTo(), "=", assetColumns));
        }
        if (expr.getNotEqualTo() != null) {
            clauses.add(evalComparison(expr.getNotEqualTo(), "!=", assetColumns));
        }
        if (expr.getGreaterThan() != null) {
            clauses.add(evalComparison(expr.getGreaterThan(), ">", assetColumns));
        }
        if (expr.getLessThan() != null) {
            clauses.add(evalComparison(expr.getLessThan(), "<", assetColumns));
        }
        if (expr.getGreaterThanOrEqualTo() != null) {
            clauses.add(evalComparison(expr.getGreaterThanOrEqualTo(), ">=", assetColumns));
        }
        if (expr.getLessThanOrEqualTo() != null) {
            clauses.add(evalComparison(expr.getLessThanOrEqualTo(), "<=", assetColumns));
        }
        if (expr.getLike() != null) {
            clauses.add(evalComparison(expr.getLike(), "LIKE", assetColumns));
        }
        if (expr.getNotLike() != null) {
            clauses.add(evalComparison(expr.getNotLike(), "NOT LIKE", assetColumns));
        }
        if (expr.getIn() != null) {
            clauses.add(evalListComparison(expr.getIn(), "IN", assetColumns));
        }
        if (expr.getNotIn() != null) {
            clauses.add(evalListComparison(expr.getNotIn(), "NOT IN", assetColumns));
        }
        if (expr.getIsNull() != null) {
            clauses.add(evalColumnOnly(expr.getIsNull(), "IS NULL", assetColumns));
        }
        if (expr.getIsNotNull() != null) {
            clauses.add(evalColumnOnly(expr.getIsNotNull(), "IS NOT NULL", assetColumns));
        }
        if (clauses.size() != 1) {
            throw new IllegalArgumentException(
                    "RowFilterExpression must specify exactly one operator (e.g. equalTo, in, isNull, like).");
        }
        return clauses.get(0);
    }

    private static String evalComparison(ComparisonExpression c, String op, Set<String> assetColumns) {
        String col = validateColumn(c.getColumnName(), assetColumns);
        if (c.getValue() == null) {
            throw new IllegalArgumentException("RowFilter operator '" + op + "' requires a non-null value.");
        }
        return col + " " + op + " '" + c.getValue().replace("'", "''") + "'";
    }

    private static String evalListComparison(ListComparisonExpression c, String op, Set<String> assetColumns) {
        String col = validateColumn(c.getColumnName(), assetColumns);
        if (c.getValues() == null || c.getValues().isEmpty()) {
            throw new IllegalArgumentException("RowFilter operator '" + op + "' requires at least one value.");
        }
        String joined = c.getValues().stream()
                .map(v -> "'" + (v == null ? "" : v.replace("'", "''")) + "'")
                .collect(Collectors.joining(", "));
        return col + " " + op + " (" + joined + ")";
    }

    private static String evalColumnOnly(ColumnOnlyExpression c, String op, Set<String> assetColumns) {
        String col = validateColumn(c.getColumnName(), assetColumns);
        return col + " " + op;
    }

    private static String validateColumn(String colName, Set<String> assetColumns) {
        if (colName == null || colName.isBlank()) {
            throw new IllegalArgumentException("RowFilter expression requires a non-blank columnName.");
        }
        String trimmed = colName.trim();
        if (!assetColumns.isEmpty() && !assetColumns.contains(trimmed)) {
            throw new IllegalArgumentException(
                    "Column '" + trimmed + "' does not exist in asset schema " + assetColumns + ".");
        }
        return trimmed;
    }

    /**
     * Extracts column names from an Asset's metadata forms if any form JSON contains a {@code columns} array
     * (either array of column objects with {@code name} or array of column name strings).
     */
    public static Set<String> extractKnownAssetColumns(Asset asset, ObjectMapper mapper) {
        Set<String> cols = new LinkedHashSet<>();
        if (asset == null || asset.getFormsOutput() == null || mapper == null) {
            return cols;
        }
        for (FormOutput form : asset.getFormsOutput()) {
            if (form.getContent() == null || form.getContent().isBlank()) {
                continue;
            }
            try {
                JsonNode root = mapper.readTree(form.getContent());
                JsonNode columnsNode = root.get("columns");
                if (columnsNode != null && columnsNode.isArray()) {
                    for (JsonNode elem : columnsNode) {
                        if (elem.isTextual() && !elem.asText().isBlank()) {
                            cols.add(elem.asText().trim());
                        } else if (elem.isObject() && elem.has("name") && elem.get("name").isTextual()) {
                            String name = elem.get("name").asText().trim();
                            if (!name.isEmpty()) {
                                cols.add(name);
                            }
                        }
                    }
                }
            } catch (Exception ignored) {
                // Non-JSON or unrelated form content is ignored for column extraction
            }
        }
        return cols;
    }
}
