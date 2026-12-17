package com.challazo.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

/** The V2/V3 migrations: tables, constraints and seeded products. */
@IntegrationTest
class CatalogMigrationTest {

    @Autowired
    JdbcTemplate jdbc;

    @Test
    void seedsTheDefaultProducts() {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT name, category, associate_all_niat_campuses, is_active FROM products ORDER BY name");
        assertThat(rows).extracting(r -> r.get("name"))
                .containsExactly("General", "NIAT", "NxtWave Academy", "NxtWave Launchpad");
        assertThat(rows).extracting(r -> r.get("category"))
                .containsExactly("GENERAL", "NIAT", "NON_NIAT", "NON_NIAT");
        assertThat(rows).extracting(r -> r.get("associate_all_niat_campuses"))
                .containsExactly(false, true, false, false);
        assertThat(rows).allSatisfy(r -> assertThat(r.get("is_active")).isEqualTo(true));
    }

    @Test
    void allowsOnlyOneGeneralProduct() {
        assertThatThrownBy(() -> jdbc.update("INSERT INTO products (name, category) VALUES ('Other', 'GENERAL')"))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void productNamesAreUniqueIgnoringCase() {
        assertThatThrownBy(() -> jdbc.update("INSERT INTO products (name, category) VALUES ('niat', 'NON_NIAT')"))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void associateAllNiatCampusesOnlyForNiat() {
        assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO products (name, category, associate_all_niat_campuses) VALUES ('X', 'NON_NIAT', true)"))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void universityDefaultsToNiatAndTotalStudentsIsOptional() {
        UUID id = insertUniversity("Campus A", "Hyderabad");
        Map<String, Object> row = jdbc.queryForMap(
                "SELECT college_type, total_students FROM universities WHERE id = ?", id);
        assertThat(row.get("college_type")).isEqualTo("NIAT");
        assertThat(row.get("total_students")).isNull();
    }

    @Test
    void batchNameIsUniquePerUniversityOnly() {
        UUID a = insertUniversity("Campus A", "Hyderabad");
        UUID b = insertUniversity("Campus B", "Pune");
        insertBatch(a, "Batch A");
        insertBatch(b, "Batch A");
        assertThatThrownBy(() -> insertBatch(a, "batch a"))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void batchMustBelongToAnExistingUniversity() {
        assertThatThrownBy(() -> insertBatch(UUID.randomUUID(), "2024-2028"))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void deletingAUniversityDeletesItsBatches() {
        UUID a = insertUniversity("Campus A", "Hyderabad");
        insertBatch(a, "2024-2028");
        jdbc.update("DELETE FROM universities WHERE id = ?", a);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM batches WHERE university_id = ?", Integer.class, a))
                .isZero();
    }

    @Test
    void universitiesAndBatchesAreActiveByDefaultAndBatchHeadcountIsOptional() {
        UUID a = insertUniversity("Campus A", "Hyderabad");
        UUID batch = jdbc.queryForObject(
                "INSERT INTO batches (university_id, name) VALUES (?, '2026') RETURNING id", UUID.class, a);
        assertThat(jdbc.queryForObject("SELECT is_active FROM universities WHERE id = ?", Boolean.class, a)).isTrue();
        Map<String, Object> row = jdbc.queryForMap("SELECT is_active, total_students FROM batches WHERE id = ?", batch);
        assertThat(row.get("is_active")).isEqualTo(true);
        assertThat(row.get("total_students")).isNull();
        // When set, it is still at least 1.
        assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO batches (university_id, name, total_students) VALUES (?, '2027', 0)", a))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    private UUID insertUniversity(String name, String location) {
        return jdbc.queryForObject(
                "INSERT INTO universities (name, location) VALUES (?, ?) RETURNING id", UUID.class, name, location);
    }

    private void insertBatch(UUID universityId, String name) {
        jdbc.update("INSERT INTO batches (university_id, name, total_students) VALUES (?, ?, 60)", universityId, name);
    }
}
