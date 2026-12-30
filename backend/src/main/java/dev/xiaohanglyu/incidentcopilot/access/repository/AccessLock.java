package dev.xiaohanglyu.incidentcopilot.access.repository;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Serializes every access management write: role and status changes, membership, project
 * status, and the first-admin bootstrap. Writes are rare, so one lock is simple and
 * enough. Each write takes it first, then rechecks the actor's privileges and the
 * invariants against committed data, so concurrent requests cannot both pass a check
 * that only one of them may pass.
 */
@Component
public class AccessLock {

    // Any constant works; it only has to be the same for every writer.
    private static final long LOCK_KEY = 3_003_001L;

    private final JdbcClient jdbcClient;

    AccessLock(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    /**
     * Holds the lock until the surrounding transaction ends. Must run in a transaction.
     */
    public void acquire() {
        jdbcClient.sql("SELECT pg_advisory_xact_lock(:key)").param("key", LOCK_KEY).query().listOfRows();
    }
}
