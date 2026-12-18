package dev.xiaohanglyu.incidentcopilot.tool.config;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties("incident-copilot.ai.tool-execution")
public record ToolExecutionProperties(@DefaultValue("5s") Duration timeout, @DefaultValue("32768") int maxResultBytes) {
    public ToolExecutionProperties {
        if (!timeout.isPositive() || maxResultBytes <= 0) {
            throw new IllegalArgumentException("Tool timeout and result byte limit must be positive");
        }
    }
}
