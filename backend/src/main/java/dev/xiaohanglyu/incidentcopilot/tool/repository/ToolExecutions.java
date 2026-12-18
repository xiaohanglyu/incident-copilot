package dev.xiaohanglyu.incidentcopilot.tool.repository;

import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.tool.domain.InvestigationScope;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class ToolExecutions {
    private final JdbcClient jdbc;

    public ToolExecutions(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public UUID start(UUID requestId, UUID actor, InvestigationScope scope, String name) {
        return jdbc.sql("""
                INSERT INTO tool_execution (request_id, executed_by, project_id, incident_id, session_id, tool_name, status)
                VALUES (?, ?, ?, ?, ?, ?, 'RUNNING') RETURNING id
                """).params(requestId, actor, scope.projectId(), scope.incidentId(), scope.sessionId(), name)
                .query(UUID.class).single();
    }

    public void reject(UUID requestId, UUID actor, InvestigationScope verified, String code, long durationMs) {
        jdbc.sql("""
                INSERT INTO tool_execution (request_id, executed_by, project_id, incident_id, session_id,
                                            status, error_code, duration_ms)
                VALUES (?, ?, ?, ?, ?, 'FAILED', ?, ?)
                """).params(requestId, actor, verified == null ? null : verified.projectId(),
                        verified == null ? null : verified.incidentId(), verified == null ? null : verified.sessionId(),
                        code, durationMs).update();
    }

    public boolean finish(UUID id, long durationMs, String errorCode) {
        String status = switch (errorCode) {
            case null -> "SUCCEEDED";
            case "EXECUTION_TIMEOUT" -> "TIMED_OUT";
            default -> "FAILED";
        };
        return jdbc.sql("""
                UPDATE tool_execution SET status = ?, duration_ms = ?, error_code = ?
                WHERE id = ? AND status = 'RUNNING'
                """).params(status, durationMs, errorCode, id).update() == 1;
    }
}
