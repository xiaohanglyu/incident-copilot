package dev.xiaohanglyu.incidentcopilot.tool.domain;

import java.util.UUID;

public record InvestigationScope(UUID projectId, UUID incidentId, UUID sessionId) {}
