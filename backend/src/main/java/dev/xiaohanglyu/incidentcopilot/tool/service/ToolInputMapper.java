package dev.xiaohanglyu.incidentcopilot.tool.service;

import java.util.UUID;
import java.util.regex.Pattern;

import dev.xiaohanglyu.incidentcopilot.tool.domain.ToolChecks;
import dev.xiaohanglyu.incidentcopilot.tool.exception.ToolErrors;
import jakarta.validation.Validator;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.MapperFeature;
import tools.jackson.databind.ValueDeserializer;
import tools.jackson.databind.cfg.CoercionAction;
import tools.jackson.databind.cfg.CoercionInputShape;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.module.SimpleModule;
import tools.jackson.databind.type.LogicalType;

/**
 * Strict binding is local to tool arguments. Optional fields may be omitted, never explicitly null.
 */
@Component
public class ToolInputMapper {
    private final Validator validator;
    private final JsonMapper mapper = JsonMapper.builder()
            .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT)
            .disable(MapperFeature.ALLOW_COERCION_OF_SCALARS)
            .withCoercionConfig(LogicalType.Textual, config -> config
                    .setCoercion(CoercionInputShape.Integer, CoercionAction.Fail)
                    .setCoercion(CoercionInputShape.Float, CoercionAction.Fail)
                    .setCoercion(CoercionInputShape.Boolean, CoercionAction.Fail))
            .addModule(new SimpleModule().addDeserializer(UUID.class, new CanonicalUuid()))
            .build();

    public ToolInputMapper(Validator validator) {
        this.validator = validator;
    }

    public <I extends Record> I read(JsonNode arguments, Class<I> type) {
        if (arguments == null || !arguments.isObject() || arguments.valueStream().anyMatch(JsonNode::isNull)) {
            throw ToolErrors.invalid();
        }

        I input;
        try {
            input = mapper.treeToValue(arguments, type);
        } catch (JacksonException invalid) {
            throw ToolErrors.invalid();
        }

        if (!validator.validate(input, ToolChecks.class).isEmpty()) {
            throw ToolErrors.invalid();
        }
        return input;
    }

    // Jackson also accepts Base64 UUIDs, which are outside the published uuid format.
    private static final class CanonicalUuid extends ValueDeserializer<UUID> {
        private static final Pattern UUID_TEXT = Pattern.compile("(?i)[a-f0-9]{8}(-[a-f0-9]{4}){3}-[a-f0-9]{12}");

        @Override
        public UUID deserialize(JsonParser parser, DeserializationContext context) {
            if (!parser.hasToken(JsonToken.VALUE_STRING) || !UUID_TEXT.matcher(parser.getString()).matches()) {
                return context.reportInputMismatch(UUID.class, "Expected a UUID");
            }
            return UUID.fromString(parser.getString());
        }
    }
}
