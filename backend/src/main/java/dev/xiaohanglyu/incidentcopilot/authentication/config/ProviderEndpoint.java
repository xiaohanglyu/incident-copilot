package dev.xiaohanglyu.incidentcopilot.authentication.config;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;

/**
 * An identity provider URL the backend sends browsers or tokens to: absolute, with a
 * host, and HTTPS. Plain HTTP is accepted only for a loopback host, so local and test
 * providers work while a deployment cannot fall back to an unencrypted endpoint.
 *
 * <p>Checked from the text alone; nothing is contacted. A {@code null} value is left to
 * {@code @NotNull}.
 */
@Documented
@Constraint(validatedBy = ProviderEndpointValidator.class)
@Target({ ElementType.FIELD, ElementType.METHOD, ElementType.PARAMETER, ElementType.RECORD_COMPONENT })
@Retention(RetentionPolicy.RUNTIME)
public @interface ProviderEndpoint {

    String message() default "must be an absolute https URL; plain http is allowed only for localhost";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};
}
