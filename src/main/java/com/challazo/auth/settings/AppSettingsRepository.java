package com.challazo.auth.settings;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** app_settings: one JSON value per key. Plain JDBC because the value is jsonb. */
@Repository
public class AppSettingsRepository {

    private final JdbcTemplate jdbc;

    public AppSettingsRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<String> findJson(String key) {
        List<String> rows = jdbc.queryForList("SELECT value::text FROM app_settings WHERE key = ?", String.class, key);
        return rows.stream().findFirst();
    }

    public void saveJson(String key, String json, UUID updatedBy) {
        jdbc.update("""
                INSERT INTO app_settings (key, value, updated_by) VALUES (?, ?::jsonb, ?)
                ON CONFLICT (key) DO UPDATE SET value = EXCLUDED.value, updated_by = EXCLUDED.updated_by
                """, key, json, updatedBy);
    }
}
