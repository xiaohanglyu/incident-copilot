package dev.xiaohanglyu.incidentcopilot.tool.domain;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

import tools.jackson.databind.JsonNode;

/**
 * Checks a tool's input against its JSON Schema. Supports the small part of JSON Schema
 * the tools use: an object with typed properties, required names, and no other
 * properties. A schema that uses anything else is refused when the tool is defined, so a
 * keyword is never silently ignored.
 */
public final class ToolInputValidator {

    private static final Set<String> OBJECT_KEYWORDS = Set.of("type", "description", "properties", "required",
            "additionalProperties");
    private static final Set<String> PROPERTY_KEYWORDS = Set.of("type", "description", "pattern", "minLength",
            "maxLength", "minimum", "maximum", "format");
    private static final Set<String> PROPERTY_TYPES = Set.of("string", "integer", "number", "boolean");
    private static final Map<String, Pattern> FORMATS = Map.of("uuid",
            Pattern.compile("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}"));

    private ToolInputValidator() {
    }

    /** Throws unless the schema describes a closed object with only supported keywords. */
    public static void requireSupported(JsonNode schema) {
        if (schema == null || !schema.isObject()) {
            throw new IllegalArgumentException("An input schema must be a JSON object");
        }
        requireKnownKeywords(schema, OBJECT_KEYWORDS, "the schema");
        if (!"object".equals(schema.path("type").asString(null))) {
            throw new IllegalArgumentException("An input schema must have type object");
        }
        if (!schema.path("additionalProperties").isBoolean() || schema.path("additionalProperties").asBoolean()) {
            throw new IllegalArgumentException("An input schema must set additionalProperties to false");
        }

        JsonNode properties = schema.path("properties");
        if (!properties.isObject()) {
            throw new IllegalArgumentException("An input schema must have a properties object");
        }
        for (Map.Entry<String, JsonNode> property : properties.properties()) {
            requireSupportedProperty(property.getKey(), property.getValue());
        }

        JsonNode required = schema.path("required");
        if (required.isMissingNode()) {
            return;
        }
        if (!required.isArray()) {
            throw new IllegalArgumentException("required must be an array of property names");
        }
        for (JsonNode name : required) {
            if (!name.isString() || !properties.has(name.asString())) {
                throw new IllegalArgumentException("required names an undeclared property: " + name);
            }
        }
    }

    /**
     * What is wrong with the input, one message per problem, or an empty list when the
     * schema accepts it. The schema must have passed {@link #requireSupported}.
     */
    public static List<String> findProblems(JsonNode schema, JsonNode input) {
        if (input == null || !input.isObject()) {
            return List.of("The input must be a JSON object.");
        }

        List<String> problems = new ArrayList<>();
        JsonNode properties = schema.path("properties");
        for (String name : input.propertyNames()) {
            if (!properties.has(name)) {
                problems.add(name + " is not an input of this tool.");
            }
        }
        for (JsonNode name : schema.path("required")) {
            if (!input.has(name.asString())) {
                problems.add(name.asString() + " is required.");
            }
        }
        for (Map.Entry<String, JsonNode> property : properties.properties()) {
            JsonNode value = input.get(property.getKey());
            if (value != null) {
                checkValue(property.getKey(), property.getValue(), value, problems);
            }
        }
        return List.copyOf(problems);
    }

    private static void requireSupportedProperty(String name, JsonNode property) {
        if (!property.isObject()) {
            throw new IllegalArgumentException("Property " + name + " must be described by an object");
        }
        requireKnownKeywords(property, PROPERTY_KEYWORDS, "property " + name);

        List<String> types = typesOf(property);
        if (types.isEmpty() || !PROPERTY_TYPES.containsAll(types) || new HashSet<>(types).size() != types.size()) {
            throw new IllegalArgumentException("Property " + name + " must have one or more of " + PROPERTY_TYPES);
        }
        if (property.has("pattern")) {
            try {
                Pattern.compile(property.get("pattern").asString());
            } catch (PatternSyntaxException exception) {
                throw new IllegalArgumentException("Property " + name + " has an invalid pattern", exception);
            }
        }
        if (property.has("format") && !FORMATS.containsKey(property.get("format").asString(""))) {
            throw new IllegalArgumentException("Property " + name + " uses an unsupported format");
        }
        for (String bound : List.of("minLength", "maxLength", "minimum", "maximum")) {
            if (property.has(bound) && !property.get(bound).isNumber()) {
                throw new IllegalArgumentException("Property " + name + " must give " + bound + " as a number");
            }
        }
    }

    private static void requireKnownKeywords(JsonNode node, Set<String> keywords, String where) {
        for (String keyword : node.propertyNames()) {
            if (!keywords.contains(keyword)) {
                throw new IllegalArgumentException("Unsupported keyword in " + where + ": " + keyword);
            }
        }
    }

    private static void checkValue(String name, JsonNode property, JsonNode value, List<String> problems) {
        List<String> types = typesOf(property);
        if (types.stream().noneMatch(type -> hasType(value, type))) {
            problems.add(name + " must be " + String.join(" or ", types) + ".");
            return;
        }

        if (value.isString()) {
            checkString(name, property, value.asString(), problems);
        }
        if (value.isNumber()) {
            checkNumber(name, property, value, problems);
        }
    }

    private static void checkString(String name, JsonNode property, String value, List<String> problems) {
        int length = value.codePointCount(0, value.length());
        if (property.has("minLength") && length < property.get("minLength").asInt()) {
            problems.add(name + " must be at least " + property.get("minLength").asInt() + " characters.");
        }
        if (property.has("maxLength") && length > property.get("maxLength").asInt()) {
            problems.add(name + " must be at most " + property.get("maxLength").asInt() + " characters.");
        }
        if (property.has("pattern") && !Pattern.compile(property.get("pattern").asString()).matcher(value).find()) {
            problems.add(name + " does not have the expected form.");
        }
        if (property.has("format") && !FORMATS.get(property.get("format").asString()).matcher(value).matches()) {
            problems.add(name + " must be a " + property.get("format").asString() + ".");
        }
    }

    private static void checkNumber(String name, JsonNode property, JsonNode value, List<String> problems) {
        if (property.has("minimum") && value.decimalValue().compareTo(property.get("minimum").decimalValue()) < 0) {
            problems.add(name + " must be at least " + property.get("minimum") + ".");
        }
        if (property.has("maximum") && value.decimalValue().compareTo(property.get("maximum").decimalValue()) > 0) {
            problems.add(name + " must be at most " + property.get("maximum") + ".");
        }
    }

    private static boolean hasType(JsonNode value, String type) {
        return switch (type) {
            case "string" -> value.isString();
            case "integer" -> value.isIntegralNumber();
            case "number" -> value.isNumber();
            case "boolean" -> value.isBoolean();
            default -> false;
        };
    }

    private static List<String> typesOf(JsonNode property) {
        JsonNode type = property.path("type");
        if (type.isString()) {
            return List.of(type.asString());
        }
        if (type.isArray()) {
            List<String> types = new ArrayList<>();
            for (JsonNode each : type) {
                types.add(each.asString(""));
            }
            return types;
        }
        return List.of();
    }
}
