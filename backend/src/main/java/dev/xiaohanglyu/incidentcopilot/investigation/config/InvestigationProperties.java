package dev.xiaohanglyu.incidentcopilot.investigation.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.core.io.Resource;

/**
 * How the backend instructs the model in an investigation.
 *
 * @param systemPrompt the UTF-8 instructions sent first in every investigation call, in
 *        every project. A {@code classpath:} or {@code file:} location, read once at startup.
 */
@ConfigurationProperties("incident-copilot.ai.investigation")
public record InvestigationProperties(@DefaultValue("classpath:prompts/investigation.md") Resource systemPrompt) {
}
