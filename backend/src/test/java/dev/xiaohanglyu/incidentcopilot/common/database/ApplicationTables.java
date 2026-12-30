package dev.xiaohanglyu.incidentcopilot.common.database;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * The six application tables under the names V5 gave them, and the plural names they
 * had before it. Upgrade tests read a database at either version through it and compare
 * the results directly.
 */
final class ApplicationTables {

    static final Map<String, String> PLURAL_NAMES = orderedMap(
            "app_user", "users",
            "project", "projects",
            "role", "roles",
            "user_role", "user_roles",
            "project_user_role", "project_user_roles",
            "system_initialization", "system_initializations");

    private ApplicationTables() {
    }

    /**
     * Every row of every table as JSON, keyed by the singular name, from a database at V5 or later.
     */
    static Map<String, List<String>> contents(JdbcTemplate database) {
        return contents(database, false);
    }

    /**
     * The same, from a database before V5, where the tables still have their plural names.
     */
    static Map<String, List<String>> contentsBeforeRename(JdbcTemplate database) {
        return contents(database, true);
    }

    // Read in UTC on one connection, so timestamps print alike whatever the session's zone.
    private static Map<String, List<String>> contents(JdbcTemplate database, boolean isBeforeRename) {
        return database.execute((ConnectionCallback<Map<String, List<String>>>) connection -> {
            Map<String, List<String>> contents = new LinkedHashMap<>();
            try (Statement statement = connection.createStatement()) {
                statement.execute("SET TIME ZONE 'UTC'");

                for (Map.Entry<String, String> table : PLURAL_NAMES.entrySet()) {
                    String name = isBeforeRename ? table.getValue() : table.getKey();
                    contents.put(table.getKey(), rows(statement, "SELECT to_jsonb(t)::text FROM " + name + " t ORDER BY 1"));
                }
            } finally {
                try (Statement reset = connection.createStatement()) {
                    reset.execute("RESET TIME ZONE");
                }
            }
            return contents;
        });
    }

    private static List<String> rows(Statement statement, String query) throws SQLException {
        List<String> rows = new ArrayList<>();
        try (ResultSet resultSet = statement.executeQuery(query)) {
            while (resultSet.next()) {
                rows.add(resultSet.getString(1));
            }
        }
        return rows;
    }

    private static Map<String, String> orderedMap(String... pairs) {
        Map<String, String> orderedEntries = new LinkedHashMap<>();
        for (int index = 0; index < pairs.length; index += 2) {
            orderedEntries.put(pairs[index], pairs[index + 1]);
        }
        return orderedEntries;
    }
}
