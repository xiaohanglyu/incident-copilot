package dev.xiaohanglyu.incidentcopilot.support;

import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * The PostgreSQL images tests run against. Every test uses {@link #current()}, the
 * version Compose runs. {@link #UPGRADE_SOURCE} is only the starting point of the
 * upgrade tests.
 */
public final class PostgresImages {

    public static final String CURRENT = "postgres:18.7";
    public static final String UPGRADE_SOURCE = "postgres:17.2";

    private PostgresImages() {
    }

    public static PostgreSQLContainer current() {
        return new PostgreSQLContainer(CURRENT);
    }
}
