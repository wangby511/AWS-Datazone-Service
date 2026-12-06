package com.example.utils;

import com.example.constant.Constants;
import com.example.model.AssetType;
import com.example.model.AssetType.FormEntryOutput;
import com.example.model.FormType;
import com.example.model.FormType.FormTypeModel;
import com.example.model.StatusEnums.FormTypeStatus;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Parses and validates AWS DataZone FormType Smithy structure definitions and enforces
 * runtime JSON content validation against those schemas during Asset creation/revision.
 */
public class FormSchemaValidator {

    private static final Pattern STRUCTURE_HEADER = Pattern.compile("\\bstructure\\s+([A-Za-z_][A-Za-z0-9_]*)\\s*\\{");
    private static final Pattern FIELD_DECL = Pattern.compile("^([A-Za-z_][A-Za-z0-9_]*)\\s*:\\s*([A-Za-z0-9_.#]+)$");

    private static final Set<String> STRING_TYPES = Set.of("String", "Timestamp", "Blob");
    private static final Set<String> INTEGER_TYPES = Set.of("Byte", "Short", "Integer", "Long", "BigInteger");
    private static final Set<String> FLOAT_TYPES = Set.of("Float", "Double", "BigDecimal");
    private static final Set<String> BOOLEAN_TYPES = Set.of("Boolean");
    private static final Set<String> LIST_TYPES = Set.of("List", "StringList", "DocumentList");
    private static final Set<String> OBJECT_TYPES = Set.of("Map", "Document", "Structure");

    private FormSchemaValidator() {}

    public record FieldSpec(String name, String smithyType, boolean required) {}

    public record ParsedFormSchema(String structureName, Map<String, FieldSpec> fields) {}

    /**
     * Parses a FormType's Smithy DSL string and validates its structure syntax.
     * Throws {@link IllegalArgumentException} with a descriptive message if malformed.
     */
    public static ParsedFormSchema parseAndValidateSmithy(String smithyDsl, String expectedTypeName) {
        if (smithyDsl == null || smithyDsl.isBlank()) {
            throw new IllegalArgumentException("FormType model.smithy must not be empty.");
        }

        // Strip single-line comments (// ...) outside string literals
        String cleaned = stripComments(smithyDsl);

        Matcher headerMatcher = STRUCTURE_HEADER.matcher(cleaned);
        if (!headerMatcher.find()) {
            throw new IllegalArgumentException(
                    "Invalid Smithy model: expected a 'structure <Name> { ... }' declaration.");
        }

        String structureName = headerMatcher.group(1);
        int openBraceIdx = headerMatcher.end() - 1;
        int closeBraceIdx = findMatchingBrace(cleaned, openBraceIdx);
        if (closeBraceIdx < 0) {
            throw new IllegalArgumentException("Invalid Smithy model: unmatched '{' in structure " + structureName + ".");
        }

        if (expectedTypeName != null && !expectedTypeName.isBlank()) {
            String expectedSimpleName = expectedTypeName.contains(".")
                    ? expectedTypeName.substring(expectedTypeName.lastIndexOf('.') + 1)
                    : expectedTypeName;
            if (!structureName.equals(expectedSimpleName)) {
                throw new IllegalArgumentException(
                        "Smithy structure name '" + structureName + "' must match FormType name '" + expectedSimpleName + "'.");
            }
        }

        String body = cleaned.substring(openBraceIdx + 1, closeBraceIdx);
        Map<String, FieldSpec> fields = parseStructureBody(body);
        if (fields.isEmpty()) {
            throw new IllegalArgumentException("Invalid Smithy model: structure '" + structureName + "' must define at least one field.");
        }

        return new ParsedFormSchema(structureName, fields);
    }

    /**
     * Validates a form's JSON {@code content} string against a {@link ParsedFormSchema}.
     * Returns {@code null} if valid, or a descriptive validation error message if invalid.
     */
    public static String validateFormContent(
            String formName,
            String contentJson,
            ParsedFormSchema schema,
            ObjectMapper mapper) {
        if (contentJson == null || contentJson.isBlank()) {
            List<String> missing = new ArrayList<>();
            for (FieldSpec field : schema.fields().values()) {
                if (field.required()) {
                    missing.add(field.name());
                }
            }
            if (!missing.isEmpty()) {
                return "Form '" + formName + "' is missing required fields: " + missing + ".";
            }
            return null;
        }

        JsonNode root;
        try {
            root = mapper.readTree(contentJson);
        } catch (Exception e) {
            return "Form '" + formName + "' content must be valid JSON.";
        }
        if (root == null || !root.isObject()) {
            return "Form '" + formName + "' content must be a JSON object.";
        }

        // 1. Check all @required fields are present and non-null
        for (FieldSpec field : schema.fields().values()) {
            if (field.required()) {
                JsonNode val = root.get(field.name());
                if (val == null || val.isNull() || (val.isTextual() && val.asText().isBlank())) {
                    return "Form '" + formName + "' is missing required field '" + field.name() + "'.";
                }
            }
        }

        // 2. Check all provided fields are declared and match their Smithy type
        var fieldIter = root.fields();
        while (fieldIter.hasNext()) {
            Map.Entry<String, JsonNode> entry = fieldIter.next();
            String key = entry.getKey();
            JsonNode value = entry.getValue();
            FieldSpec spec = schema.fields().get(key);
            if (spec == null) {
                return "Form '" + formName + "' contains undeclared field '" + key
                        + "' not defined in FormType '" + schema.structureName() + "'.";
            }
            if (value == null || value.isNull()) {
                continue;
            }
            String typeErr = checkJsonValueMatchesSmithyType(formName, key, value, spec.smithyType());
            if (typeErr != null) {
                return typeErr;
            }
        }

        return null;
    }

    private static String checkJsonValueMatchesSmithyType(
            String formName, String fieldName, JsonNode value, String rawType) {
        String simpleType = rawType.contains("#")
                ? rawType.substring(rawType.lastIndexOf('#') + 1)
                : (rawType.contains(".") ? rawType.substring(rawType.lastIndexOf('.') + 1) : rawType);

        if (STRING_TYPES.contains(simpleType)) {
            if (!value.isTextual()) {
                return "Form '" + formName + "' field '" + fieldName + "' expects " + simpleType + " (JSON string).";
            }
        } else if (INTEGER_TYPES.contains(simpleType)) {
            if (!value.isIntegralNumber()) {
                return "Form '" + formName + "' field '" + fieldName + "' expects " + simpleType + " (JSON integer).";
            }
        } else if (FLOAT_TYPES.contains(simpleType)) {
            if (!value.isNumber()) {
                return "Form '" + formName + "' field '" + fieldName + "' expects " + simpleType + " (JSON number).";
            }
        } else if (BOOLEAN_TYPES.contains(simpleType)) {
            if (!value.isBoolean()) {
                return "Form '" + formName + "' field '" + fieldName + "' expects Boolean (JSON boolean).";
            }
        } else if (LIST_TYPES.contains(simpleType) || simpleType.endsWith("List")) {
            if (!value.isArray()) {
                return "Form '" + formName + "' field '" + fieldName + "' expects " + simpleType + " (JSON array).";
            }
        } else if (OBJECT_TYPES.contains(simpleType) || simpleType.endsWith("Map")) {
            if (!value.isObject()) {
                return "Form '" + formName + "' field '" + fieldName + "' expects " + simpleType + " (JSON object).";
            }
        }
        return null;
    }

    private static Map<String, FieldSpec> parseStructureBody(String body) {
        Map<String, FieldSpec> fields = new LinkedHashMap<>();
        int i = 0;
        int n = body.length();
        boolean currentRequired = false;

        while (i < n) {
            i = skipWhitespaceAndCommas(body, i);
            if (i >= n) {
                break;
            }

            if (body.charAt(i) == '@') {
                // Parse trait annotation: @name or @ns#name or @name(...)
                int start = i;
                i++;
                while (i < n && !Character.isWhitespace(body.charAt(i)) && body.charAt(i) != '(' && body.charAt(i) != ',') {
                    i++;
                }
                String traitName = body.substring(start + 1, i);
                if ("required".equals(traitName) || traitName.endsWith("#required")) {
                    currentRequired = true;
                }
                // Skip optional (...) argument list on trait
                int j = i;
                while (j < n && Character.isWhitespace(body.charAt(j))) {
                    j++;
                }
                if (j < n && body.charAt(j) == '(') {
                    int closeParen = findMatchingDelimiter(body, j, '(', ')');
                    if (closeParen < 0) {
                        throw new IllegalArgumentException("Invalid Smithy model: unmatched '(' in trait @" + traitName + ".");
                    }
                    i = closeParen + 1;
                }
            } else {
                // Parse member declaration up to newline, comma, or next '@'
                int start = i;
                while (i < n && body.charAt(i) != '\n' && body.charAt(i) != '\r' && body.charAt(i) != ',') {
                    i++;
                }
                String decl = body.substring(start, i).trim();
                if (!decl.isEmpty()) {
                    Matcher m = FIELD_DECL.matcher(decl);
                    if (!m.matches()) {
                        throw new IllegalArgumentException("Invalid Smithy member declaration: '" + decl + "'.");
                    }
                    String fieldName = m.group(1);
                    String fieldType = m.group(2);
                    if (fields.containsKey(fieldName)) {
                        throw new IllegalArgumentException("Duplicate field '" + fieldName + "' in Smithy structure.");
                    }
                    fields.put(fieldName, new FieldSpec(fieldName, fieldType, currentRequired));
                    currentRequired = false;
                }
            }
        }
        return fields;
    }

    private static int skipWhitespaceAndCommas(String s, int idx) {
        while (idx < s.length() && (Character.isWhitespace(s.charAt(idx)) || s.charAt(idx) == ',')) {
            idx++;
        }
        return idx;
    }

    private static int findMatchingBrace(String s, int openIdx) {
        return findMatchingDelimiter(s, openIdx, '{', '}');
    }

    private static int findMatchingDelimiter(String s, int openIdx, char open, char close) {
        int depth = 0;
        boolean inString = false;
        for (int i = openIdx; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"' && (i == 0 || s.charAt(i - 1) != '\\')) {
                inString = !inString;
            } else if (!inString) {
                if (c == open) {
                    depth++;
                } else if (c == close) {
                    depth--;
                    if (depth == 0) {
                        return i;
                    }
                }
            }
        }
        return -1;
    }

    private static String stripComments(String dsl) {
        StringBuilder sb = new StringBuilder(dsl.length());
        boolean inString = false;
        for (int i = 0; i < dsl.length(); i++) {
            char c = dsl.charAt(i);
            if (c == '"' && (i == 0 || dsl.charAt(i - 1) != '\\')) {
                inString = !inString;
                sb.append(c);
            } else if (!inString && c == '/' && i + 1 < dsl.length() && dsl.charAt(i + 1) == '/') {
                while (i < dsl.length() && dsl.charAt(i) != '\n') {
                    i++;
                }
                if (i < dsl.length()) {
                    sb.append('\n');
                }
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    /**
     * Returns true if {@code typeName} belongs to AWS DataZone's built-in managed type namespace.
     */
    public static boolean isManagedType(String typeName) {
        return typeName != null && typeName.startsWith(Constants.MANAGED_TYPE_PREFIX);
    }

    /**
     * Built-in AWS DataZone managed FormTypes surfaced via {@code SearchTypes(FORM_TYPE, managed=true)}.
     */
    public static List<FormType> getManagedFormTypes(String domainId) {
        return List.of(
                FormType.builder()
                        .name("amazon.datazone.RelationalTableFormType")
                        .revision("1")
                        .domainId(domainId)
                        .originDomainId("amazon.datazone")
                        .description("Managed form type for relational table schema metadata.")
                        .status(FormTypeStatus.ENABLED)
                        .model(FormTypeModel.builder()
                                .smithy("structure RelationalTableFormType {\n  databaseName: String\n  tableName: String\n  columns: DocumentList\n}")
                                .build())
                        .build(),
                FormType.builder()
                        .name("amazon.datazone.GlueTableFormType")
                        .revision("1")
                        .domainId(domainId)
                        .originDomainId("amazon.datazone")
                        .description("Managed form type for AWS Glue table metadata.")
                        .status(FormTypeStatus.ENABLED)
                        .model(FormTypeModel.builder()
                                .smithy("structure GlueTableFormType {\n  databaseName: String\n  tableName: String\n  tableArn: String\n  region: String\n}")
                                .build())
                        .build(),
                FormType.builder()
                        .name("amazon.datazone.RedshiftTableFormType")
                        .revision("1")
                        .domainId(domainId)
                        .originDomainId("amazon.datazone")
                        .description("Managed form type for Amazon Redshift table metadata.")
                        .status(FormTypeStatus.ENABLED)
                        .model(FormTypeModel.builder()
                                .smithy("structure RedshiftTableFormType {\n  databaseName: String\n  schemaName: String\n  tableName: String\n}")
                                .build())
                        .build()
        );
    }

    /**
     * Built-in AWS DataZone managed AssetTypes surfaced via {@code SearchTypes(ASSET_TYPE, managed=true)}.
     */
    public static List<AssetType> getManagedAssetTypes(String domainId) {
        return List.of(
                AssetType.builder()
                        .name("amazon.datazone.GlueTableAssetType")
                        .revision("1")
                        .domainId(domainId)
                        .originDomainId("amazon.datazone")
                        .description("Managed asset type for AWS Glue tables.")
                        .formsOutput(Map.of(
                                "GlueTableForm", FormEntryOutput.builder()
                                        .typeName("amazon.datazone.GlueTableFormType")
                                        .typeRevision("1")
                                        .required(false)
                                        .build()))
                        .build(),
                AssetType.builder()
                        .name("amazon.datazone.RedshiftTableAssetType")
                        .revision("1")
                        .domainId(domainId)
                        .originDomainId("amazon.datazone")
                        .description("Managed asset type for Amazon Redshift tables.")
                        .formsOutput(Map.of(
                                "RedshiftTableForm", FormEntryOutput.builder()
                                        .typeName("amazon.datazone.RedshiftTableFormType")
                                        .typeRevision("1")
                                        .required(false)
                                        .build()))
                        .build(),
                AssetType.builder()
                        .name("amazon.datazone.RelationalTableAssetType")
                        .revision("1")
                        .domainId(domainId)
                        .originDomainId("amazon.datazone")
                        .description("Managed asset type for generic relational tables.")
                        .formsOutput(Collections.emptyMap())
                        .build()
        );
    }
}
