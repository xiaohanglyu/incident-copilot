package dev.xiaohanglyu.incidentcopilot.tool.service;

import java.util.UUID;

import com.github.victools.jsonschema.generator.CustomDefinition.AttributeInclusion;
import com.github.victools.jsonschema.generator.CustomPropertyDefinition;
import com.github.victools.jsonschema.generator.Option;
import com.github.victools.jsonschema.generator.OptionPreset;
import com.github.victools.jsonschema.generator.SchemaGenerator;
import com.github.victools.jsonschema.generator.SchemaGeneratorConfigBuilder;
import com.github.victools.jsonschema.generator.SchemaVersion;
import com.github.victools.jsonschema.module.jackson.JacksonSchemaModule;
import com.github.victools.jsonschema.module.jakarta.validation.JakartaValidationModule;
import com.github.victools.jsonschema.module.jakarta.validation.JakartaValidationOption;
import dev.xiaohanglyu.incidentcopilot.tool.domain.ToolChecks;
import dev.xiaohanglyu.incidentcopilot.tool.domain.ToolTimestamp;
import org.hibernate.validator.constraints.CodePointLength;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;

/**
 * Generate the catalog contract once per registration from the record used for binding.
 */
@Component
public class ToolSchemas {
    private final SchemaGenerator generator;

    public ToolSchemas() {
        var config = new SchemaGeneratorConfigBuilder(SchemaVersion.DRAFT_2020_12, OptionPreset.PLAIN_JSON)
                .without(Option.SCHEMA_VERSION_INDICATOR)
                .with(Option.FORBIDDEN_ADDITIONAL_PROPERTIES_BY_DEFAULT)
                .with(new JacksonSchemaModule())
                .with(new JakartaValidationModule(JakartaValidationOption.NOT_NULLABLE_FIELD_IS_REQUIRED,
                        JakartaValidationOption.INCLUDE_PATTERN_EXPRESSIONS));

        // Keep record component order in the form instead of sorting fields alphabetically.
        config.forTypesInGeneral().withPropertySorter((left, right) -> 0);
        config.forFields()
                .withStringFormatResolver(field -> field.getType().getErasedType() == UUID.class ? "uuid" : null)
                .withStringMaxLengthResolver(field -> {
                    var length = field.getAnnotation(CodePointLength.class);
                    return length == null ? null : length.max();
                })
                .withCustomDefinitionProvider((field, context) -> {
                    if (field.getType().getErasedType() != ToolTimestamp.class) {
                        return null;
                    }
                    var timestamp = JsonNodeFactory.instance.objectNode();
                    timestamp.putArray("type").add("integer").add("string");
                    timestamp.put("pattern", ToolTimestamp.OFFSET.pattern());
                    return new CustomPropertyDefinition(timestamp, AttributeInclusion.YES);
                })
                .withInstanceAttributeOverride((node, field, context) -> {
                    if (ToolChecks.CONTAINS_TEXT.equals(node.path("pattern").asString(""))) {
                        node.put("pattern", ToolChecks.NON_SPACE);
                    }
                });
        generator = new SchemaGenerator(config.build());
    }

    public JsonNode generate(Class<? extends Record> type) {
        if (!type.isRecord()) {
            throw new IllegalArgumentException("Tool arguments must be a record");
        }
        var schema = generator.generateSchema(type);

        if (!"object".equals(schema.path("type").asString("")) || schema.path("additionalProperties").asBoolean(true)) {
            throw new IllegalArgumentException("Tool inputs must describe a closed object");
        }

        if (!schema.has("required")) {
            schema.putArray("required");
        }
        return schema;
    }
}
