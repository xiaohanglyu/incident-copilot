package dev.xiaohanglyu.incidentcopilot.access.repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.access.domain.AccountStatus;
import dev.xiaohanglyu.incidentcopilot.access.domain.Role;

/** Reads the column types the access tables use. */
final class Rows {

    /** Roles are listed by code, alphabetically. */
    private static final Comparator<Role> BY_CODE = Comparator.comparing(Role::name);

    private Rows() {
    }

    static Instant instant(ResultSet row, String column) throws SQLException {
        OffsetDateTime value = row.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }

    static UUID uuid(ResultSet row, String column) throws SQLException {
        return row.getObject(column, UUID.class);
    }

    static AccountStatus status(ResultSet row, String column) throws SQLException {
        return AccountStatus.valueOf(row.getString(column));
    }

    /** Roles aggregated as a comma-separated, already sorted string; null means none. */
    static List<Role> roles(ResultSet row, String column) throws SQLException {
        String codes = row.getString(column);
        if (codes == null || codes.isEmpty()) {
            return List.of();
        }
        return Arrays.stream(codes.split(",")).map(Role::valueOf).sorted(BY_CODE).toList();
    }
}
