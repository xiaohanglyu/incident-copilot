-- One investigation Send can run several tools, and each execution records the same request.
ALTER TABLE tool_execution DROP CONSTRAINT tool_execution_request_id_key;

CREATE INDEX tool_execution_request_id_idx ON tool_execution (request_id);
