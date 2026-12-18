package dev.xiaohanglyu.incidentcopilot.tool.config;

import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Tool settings.
 *
 * @param disabled the names of registered tools that cannot be used. They still show in
 *        the global catalog, as unavailable, and nowhere else. A name that matches no
 *        registered tool stops the backend.
 */
@ConfigurationProperties("incident-copilot.ai.tools")
public record ToolProperties(@DefaultValue List<String> disabled) {

    public ToolProperties {
        disabled = disabled.stream().map(String::strip).filter(name -> !name.isEmpty()).toList();
    }
}
