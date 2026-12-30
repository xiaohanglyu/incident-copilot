package dev.xiaohanglyu.incidentcopilot.incident.dto;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

import dev.xiaohanglyu.incidentcopilot.common.exception.ApiException;
import dev.xiaohanglyu.incidentcopilot.incident.domain.IncidentDetails;
import dev.xiaohanglyu.incidentcopilot.incident.domain.IncidentStatus;
import dev.xiaohanglyu.incidentcopilot.incident.domain.Severity;
import tools.jackson.databind.JsonNode;

/**
 * Reads incident request bodies. Each body may name only the fields its request accepts:
 * an unknown field, or one the server derives such as {@code status} on create, is a 400
 * rather than silently ignored.
 */
public final class IncidentInput {

    static final int MAX_TITLE_LENGTH = 200;
    static final int MAX_TEXT_LENGTH = 10_000;
    static final int MAX_SERVICES = 20;
    static final int MAX_SERVICE_LENGTH = 100;
    static final int MAX_REASON_LENGTH = 2_000;

    private static final String TITLE = "title";
    private static final String DESCRIPTION = "description";
    private static final String SEVERITY = "severity";
    private static final String AFFECTED_SERVICES = "affectedServices";
    private static final String SYMPTOMS = "symptoms";
    private static final String OCCURRED_AT = "occurredAt";
    private static final String ADDITIONAL_CONTEXT = "additionalContext";
    private static final String VERSION = "version";
    private static final String STATUS = "status";
    private static final String REASON = "reason";

    private static final Set<String> DETAIL_FIELDS = Set.of(TITLE, DESCRIPTION, SEVERITY, AFFECTED_SERVICES,
            SYMPTOMS, OCCURRED_AT, ADDITIONAL_CONTEXT);
    private static final Set<String> STATUS_FIELDS = Set.of(STATUS, VERSION, REASON);

    private IncidentInput() {
    }

    /**
     * A new incident: title, description, and severity required, everything else optional.
     */
    public static IncidentDetails newIncident(JsonNode body) {
        requireOnly(body, DETAIL_FIELDS);

        return new IncidentDetails(title(body.get(TITLE)), description(body.get(DESCRIPTION)),
                severity(body.get(SEVERITY)), services(body.get(AFFECTED_SERVICES)),
                optionalText(body.get(SYMPTOMS), SYMPTOMS), occurredAt(body.get(OCCURRED_AT)),
                optionalText(body.get(ADDITIONAL_CONTEXT), ADDITIONAL_CONTEXT));
    }

    /**
     * A detail correction: the expected version and at least one detail field.
     */
    public static DetailsChange detailsChange(JsonNode body) {
        Set<String> accepted = new LinkedHashSet<>(DETAIL_FIELDS);
        accepted.add(VERSION);
        requireOnly(body, accepted);

        long version = version(body.get(VERSION));

        if (body.propertyNames().stream().noneMatch(DETAIL_FIELDS::contains)) {
            throw ApiException.invalidRequest("Send at least one detail to change.");
        }

        return new DetailsChange(version, fieldChange(body, TITLE, IncidentInput::title),
                fieldChange(body, DESCRIPTION, IncidentInput::description),
                fieldChange(body, SEVERITY, IncidentInput::severity),
                fieldChange(body, AFFECTED_SERVICES, IncidentInput::services),
                fieldChange(body, SYMPTOMS, value -> optionalText(value, SYMPTOMS)),
                fieldChange(body, OCCURRED_AT, IncidentInput::occurredAt),
                fieldChange(body, ADDITIONAL_CONTEXT, value -> optionalText(value, ADDITIONAL_CONTEXT)));
    }

    /**
     * A status change: the target status and expected version, and an optional reason.
     */
    public static StatusChange statusChange(JsonNode body) {
        requireOnly(body, STATUS_FIELDS);

        IncidentStatus status = status(body.get(STATUS));
        long version = version(body.get(VERSION));
        String reason = optionalText(body.get(REASON), REASON);

        if (reason != null && reason.length() > MAX_REASON_LENGTH) {
            throw ApiException.invalidRequest("reason must be at most " + MAX_REASON_LENGTH + " characters.");
        }
        return new StatusChange(status, version, reason);
    }

    /**
     * A validated detail correction. Each field records whether the body named it, apart
     * from its normalized value: a supplied optional field may be null, which clears it.
     */
    public record DetailsChange(long expectedVersion, FieldChange<String> title, FieldChange<String> description,
            FieldChange<Severity> severity, FieldChange<List<String>> affectedServices, FieldChange<String> symptoms,
            FieldChange<Instant> occurredAt, FieldChange<String> additionalContext) {

        /**
         * The current details with every supplied field replaced.
         */
        public IncidentDetails applyTo(IncidentDetails current) {
            return new IncidentDetails(title.applyTo(current.title()), description.applyTo(current.description()),
                    severity.applyTo(current.severity()), affectedServices.applyTo(current.affectedServices()),
                    symptoms.applyTo(current.symptoms()), occurredAt.applyTo(current.occurredAt()),
                    additionalContext.applyTo(current.additionalContext()));
        }
    }

    /**
     * One field of a partial update. {@code Optional} cannot carry the explicit null that
     * clears an optional field, so whether the field was supplied is kept separately.
     *
     * @param value the normalized value, possibly null; meaningless when not supplied
     */
    public record FieldChange<T>(boolean isSupplied, T value) {

        public static <T> FieldChange<T> omitted() {
            return new FieldChange<>(false, null);
        }

        public static <T> FieldChange<T> supplied(T value) {
            return new FieldChange<>(true, value);
        }

        /**
         * The supplied value, or the current one when the field was left out.
         */
        public T applyTo(T current) {
            return isSupplied ? value : current;
        }
    }

    /**
     * A validated status change. The reason is null when none was given.
     */
    public record StatusChange(IncidentStatus status, long expectedVersion, String reason) {
    }

    private static void requireOnly(JsonNode body, Set<String> accepted) {
        if (body == null || !body.isObject()) {
            throw ApiException.invalidRequest("The body must be a JSON object.");
        }
        for (String field : body.propertyNames()) {
            if (!accepted.contains(field)) {
                throw ApiException.invalidRequest(field + " cannot be set in this request.");
            }
        }
    }

    // Reads the field only when the body names it, so an invalid value fails before any lookup.
    private static <T> FieldChange<T> fieldChange(JsonNode body, String field, Function<JsonNode, T> parser) {
        if (!body.has(field)) {
            return FieldChange.omitted();
        }
        return FieldChange.supplied(parser.apply(body.get(field)));
    }

    private static String title(JsonNode value) {
        String title = requiredText(value, TITLE);

        if (title.length() > MAX_TITLE_LENGTH) {
            throw ApiException.invalidRequest("title must be at most " + MAX_TITLE_LENGTH + " characters.");
        }
        return title;
    }

    private static String description(JsonNode value) {
        String description = requiredText(value, DESCRIPTION);
        requireMaxLength(description, DESCRIPTION);
        return description;
    }

    private static String requiredText(JsonNode value, String field) {
        if (value == null || !value.isString() || value.stringValue().isBlank()) {
            throw ApiException.invalidRequest(field + " is required.");
        }
        return value.stringValue().strip();
    }

    // Absent, null, and blank all mean none.
    private static String optionalText(JsonNode value, String field) {
        if (value == null || value.isNull()) {
            return null;
        }

        if (!value.isString()) {
            throw ApiException.invalidRequest(field + " must be a string or null.");
        }

        if (value.stringValue().isBlank()) {
            return null;
        }
        String text = value.stringValue().strip();
        requireMaxLength(text, field);
        return text;
    }

    private static void requireMaxLength(String text, String field) {
        if (text.length() > MAX_TEXT_LENGTH) {
            throw ApiException.invalidRequest(field + " must be at most " + MAX_TEXT_LENGTH + " characters.");
        }
    }

    private static Severity severity(JsonNode value) {
        if (value != null && value.isString()) {
            for (Severity severity : Severity.values()) {
                if (severity.name().equals(value.stringValue())) {
                    return severity;
                }
            }
        }
        throw ApiException.invalidRequest("severity must be SEV1, SEV2, SEV3, or SEV4.");
    }

    private static IncidentStatus status(JsonNode value) {
        if (value != null && value.isString()) {
            for (IncidentStatus status : IncidentStatus.values()) {
                if (status.name().equals(value.stringValue())) {
                    return status;
                }
            }
        }
        throw ApiException.invalidRequest("status must be OPEN, INVESTIGATING, RESOLVED, CLOSED, or CANCELLED.");
    }

    private static long version(JsonNode value) {
        if (value == null || !value.isIntegralNumber() || !value.canConvertToLong() || value.longValue() < 1) {
            throw ApiException.invalidRequest("version must be the incident's current version.");
        }
        return value.longValue();
    }

    // Distinct, trimmed service names in the order given. Absent or null means none, as
    // does an empty array: the reporter may not know which service is affected.
    private static List<String> services(JsonNode value) {
        if (value == null || value.isNull()) {
            return List.of();
        }

        if (!value.isArray()) {
            throw ApiException.invalidRequest("affectedServices must be an array of strings.");
        }
        Set<String> services = new LinkedHashSet<>();
        for (JsonNode element : value) {
            if (!element.isString() || element.stringValue().isBlank()) {
                throw ApiException.invalidRequest("affectedServices must contain only nonblank strings.");
            }
            String service = element.stringValue().strip();

            if (service.length() > MAX_SERVICE_LENGTH) {
                throw ApiException.invalidRequest(
                        "Each affected service must be at most " + MAX_SERVICE_LENGTH + " characters.");
            }
            services.add(service);
        }

        if (services.size() > MAX_SERVICES) {
            throw ApiException.invalidRequest("affectedServices can name at most " + MAX_SERVICES + " services.");
        }
        return new ArrayList<>(services);
    }

    // An ISO-8601 instant, such as 2026-12-16T08:30:00Z; absent or null means unknown.
    private static Instant occurredAt(JsonNode value) {
        if (value == null || value.isNull()) {
            return null;
        }

        if (!value.isString()) {
            throw ApiException.invalidRequest("occurredAt must be a UTC timestamp or null.");
        }
        try {
            return Instant.parse(value.stringValue());
        } catch (DateTimeParseException exception) {
            throw ApiException.invalidRequest("occurredAt must be a UTC timestamp such as 2026-12-16T08:30:00Z.");
        }
    }
}
