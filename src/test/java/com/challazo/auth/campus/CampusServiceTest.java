package com.challazo.auth.campus;

import static com.challazo.auth.common.AppExceptionAssert.assertError;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;

import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.jdbc.core.JdbcTemplate;

import com.challazo.auth.IntegrationTest;
import com.challazo.auth.campus.dto.BatchCreateRequest;
import com.challazo.auth.campus.dto.BatchResponse;
import com.challazo.auth.campus.dto.BatchUpdateRequest;
import com.challazo.auth.campus.dto.UniversityCreateRequest;
import com.challazo.auth.campus.dto.UniversityResponse;
import com.challazo.auth.campus.dto.UniversityUpdateRequest;

/** UniversityService and BatchService against real PostgreSQL. */
@IntegrationTest
class CampusServiceTest {

    static final UUID ADMIN = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");

    @Autowired
    JdbcTemplate jdbc;

    /** created_by points at users, so the admin must exist. */
    @BeforeEach
    void insertAdmin() {
        jdbc.update("INSERT INTO users (id, email, password_hash, first_name, role) VALUES (?, 'admin@example.com', 'x', 'A', 'admin')",
                ADMIN);
    }

    @Autowired
    UniversityService universities;

    @Autowired
    BatchService batches;

    @Autowired
    BatchRepository batchRepository;

    @Autowired
    EntityManager entityManager;

    // ----- universities ------------------------------------------------------

    @Test
    void createsWithNiatDefaultAndNoHeadcount() {
        UniversityResponse u = universities.create(new UniversityCreateRequest(" NIAT Campus ", " Hyderabad ", null, null), ADMIN);

        assertThat(u.id()).isNotNull();
        assertThat(u.name()).isEqualTo("NIAT Campus");
        assertThat(u.location()).isEqualTo("Hyderabad");
        assertThat(u.displayLabel()).isEqualTo("NIAT Campus, Hyderabad");
        assertThat(u.collegeType()).isEqualTo(CollegeType.NIAT);
        assertThat(u.totalStudents()).isNull();
        assertThat(u.createdBy()).isEqualTo(ADMIN);
        assertThat(u.createdAt()).isNotNull();
        assertThat(universities.get(u.id()).collegeType()).isEqualTo(CollegeType.NIAT);
    }

    @Test
    void storesNonNiatCollegeType() {
        UniversityResponse u = universities.create(
                new UniversityCreateRequest("Partner College", "Pune", CollegeType.NON_NIAT, null), null);
        assertThat(universities.get(u.id()).collegeType()).isEqualTo(CollegeType.NON_NIAT);
    }

    @Test
    void totalStudentsOnlyForNiat() {
        assertError(() -> universities.create(
                new UniversityCreateRequest("Partner College", "Pune", CollegeType.NON_NIAT, 100), null),
                HttpStatus.UNPROCESSABLE_CONTENT, "VALIDATION_ERROR");
    }

    @Test
    void nameAndLocationAreUniqueIgnoringCase() {
        universities.create(new UniversityCreateRequest("NIAT Campus", "Hyderabad", null, null), null);
        universities.create(new UniversityCreateRequest("NIAT Campus", "Pune", null, null), null);

        assertError(() -> universities.create(new UniversityCreateRequest("niat campus", "HYDERABAD", null, null), null),
                HttpStatus.CONFLICT, "UNIVERSITY_EXISTS");
    }

    @Test
    void listIsSortedByNameThenLocation() {
        universities.create(new UniversityCreateRequest("b campus", "Pune", null, null), null);
        universities.create(new UniversityCreateRequest("A Campus", "Pune", null, null), null);
        universities.create(new UniversityCreateRequest("A Campus", "Delhi", null, null), null);

        assertThat(universities.list()).extracting(UniversityResponse::displayLabel)
                .containsExactly("A Campus, Delhi", "A Campus, Pune", "b campus, Pune");
    }

    @Test
    void updateKeepsOmittedFieldsAndClearsHeadcountOnExplicitNull() {
        UUID id = universities.create(new UniversityCreateRequest("NIAT Campus", "Hyderabad", null, 500), null).id();

        UniversityResponse renamed = universities.update(id, new UniversityUpdateRequest("New Name", null, null));
        assertThat(renamed.name()).isEqualTo("New Name");
        assertThat(renamed.location()).isEqualTo("Hyderabad");
        assertThat(renamed.totalStudents()).isEqualTo(500);

        UniversityResponse resized = universities.update(id, new UniversityUpdateRequest(null, null, null).withTotalStudents(800));
        assertThat(resized.totalStudents()).isEqualTo(800);

        UniversityResponse cleared = universities.update(id, new UniversityUpdateRequest(null, null, null).withTotalStudents(null));
        assertThat(cleared.totalStudents()).isNull();
    }

    @Test
    void becomingNonNiatClearsHeadcount() {
        UUID id = universities.create(new UniversityCreateRequest("NIAT Campus", "Hyderabad", null, 500), null).id();

        UniversityResponse u = universities.update(id, new UniversityUpdateRequest(null, null, CollegeType.NON_NIAT));
        assertThat(u.collegeType()).isEqualTo(CollegeType.NON_NIAT);
        assertThat(u.totalStudents()).isNull();
    }

    @Test
    void updateCannotTakeAnotherUniversitysNameAndLocation() {
        universities.create(new UniversityCreateRequest("A", "Pune", null, null), null);
        UUID b = universities.create(new UniversityCreateRequest("B", "Pune", null, null), null).id();

        assertError(() -> universities.update(b, new UniversityUpdateRequest("a", null, null)),
                HttpStatus.CONFLICT, "UNIVERSITY_EXISTS");
    }

    @Test
    void unknownUniversityIs404() {
        UUID missing = UUID.randomUUID();
        assertError(() -> universities.get(missing), HttpStatus.NOT_FOUND, "UNKNOWN_UNIVERSITY");
        assertError(() -> universities.update(missing, new UniversityUpdateRequest("X", null, null)),
                HttpStatus.NOT_FOUND, "UNKNOWN_UNIVERSITY");
        assertError(() -> universities.delete(missing), HttpStatus.NOT_FOUND, "UNKNOWN_UNIVERSITY");
        assertError(() -> batches.list(missing), HttpStatus.NOT_FOUND, "UNKNOWN_UNIVERSITY");
        assertError(() -> batches.create(missing, new BatchCreateRequest("2024-2028", 60), null),
                HttpStatus.NOT_FOUND, "UNKNOWN_UNIVERSITY");
    }

    @Test
    void deletingAUniversityDeletesItsBatches() {
        UUID id = universities.create(new UniversityCreateRequest("NIAT Campus", "Hyderabad", null, null), null).id();
        UUID batch = batches.create(id, new BatchCreateRequest("2024-2028", 60), null).id();

        universities.delete(id);
        entityManager.flush();
        entityManager.clear();

        assertError(() -> universities.get(id), HttpStatus.NOT_FOUND, "UNKNOWN_UNIVERSITY");
        assertThat(batchRepository.findById(batch)).isEmpty();
    }

    // ----- batches -----------------------------------------------------------

    @Test
    void createsAndListsBatchesOfOneUniversityOnly() {
        UUID a = universities.create(new UniversityCreateRequest("Campus A", "Hyderabad", null, null), null).id();
        UUID b = universities.create(new UniversityCreateRequest("Campus B", "Pune", null, null), null).id();

        BatchResponse created = batches.create(a, new BatchCreateRequest(" 2025-2029 ", 120), ADMIN);
        batches.create(a, new BatchCreateRequest("2024-2028", 60), ADMIN);
        batches.create(b, new BatchCreateRequest("2024-2028", 90), ADMIN);

        assertThat(created.name()).isEqualTo("2025-2029");
        assertThat(created.universityId()).isEqualTo(a);
        assertThat(created.universityName()).isEqualTo("Campus A");
        assertThat(created.totalStudents()).isEqualTo(120);
        assertThat(created.createdBy()).isEqualTo(ADMIN);
        assertThat(batches.list(a)).extracting(BatchResponse::name).containsExactly("2024-2028", "2025-2029");
        assertThat(batches.list(b)).extracting(BatchResponse::totalStudents).containsExactly(90);
    }

    @Test
    void batchNameIsUniqueWithinAUniversity() {
        UUID a = universities.create(new UniversityCreateRequest("Campus A", "Hyderabad", null, null), null).id();
        batches.create(a, new BatchCreateRequest("Batch One", 60), null);
        UUID other = batches.create(a, new BatchCreateRequest("Batch Two", 60), null).id();

        assertError(() -> batches.create(a, new BatchCreateRequest("batch one", 60), null),
                HttpStatus.CONFLICT, "BATCH_EXISTS");
        assertError(() -> batches.update(a, other, new BatchUpdateRequest("BATCH ONE", null)),
                HttpStatus.CONFLICT, "BATCH_EXISTS");
    }

    @Test
    void updateRenamesAndKeepsStrengthWhenOmitted() {
        UUID a = universities.create(new UniversityCreateRequest("Campus A", "Hyderabad", null, null), null).id();
        UUID id = batches.create(a, new BatchCreateRequest("2024-2028", 60), null).id();

        BatchResponse renamed = batches.update(a, id, new BatchUpdateRequest("2024-28", null));
        assertThat(renamed.name()).isEqualTo("2024-28");
        assertThat(renamed.totalStudents()).isEqualTo(60);

        assertThat(batches.update(a, id, new BatchUpdateRequest("2024-28", 75)).totalStudents()).isEqualTo(75);
    }

    @Test
    void batchMustBelongToTheUniversityInThePath() {
        UUID a = universities.create(new UniversityCreateRequest("Campus A", "Hyderabad", null, null), null).id();
        UUID b = universities.create(new UniversityCreateRequest("Campus B", "Pune", null, null), null).id();
        UUID batchOfA = batches.create(a, new BatchCreateRequest("2024-2028", 60), null).id();

        assertError(() -> batches.update(b, batchOfA, new BatchUpdateRequest("X", null)),
                HttpStatus.CONFLICT, "BATCH_UNIVERSITY_MISMATCH");
        assertError(() -> batches.delete(b, batchOfA), HttpStatus.NOT_FOUND, "UNKNOWN_BATCH");
        assertThat(batchRepository.findById(batchOfA)).isPresent();
    }

    @Test
    void deletesABatch() {
        UUID a = universities.create(new UniversityCreateRequest("Campus A", "Hyderabad", null, null), null).id();
        UUID id = batches.create(a, new BatchCreateRequest("2024-2028", 60), null).id();

        batches.delete(a, id);

        assertThat(batches.list(a)).isEmpty();
    }

    @Test
    void unknownBatchIs404() {
        UUID a = universities.create(new UniversityCreateRequest("Campus A", "Hyderabad", null, null), null).id();
        UUID missing = UUID.randomUUID();
        assertError(() -> batches.update(a, missing, new BatchUpdateRequest("X", null)), HttpStatus.NOT_FOUND, "UNKNOWN_BATCH");
        assertError(() -> batches.delete(a, missing), HttpStatus.NOT_FOUND, "UNKNOWN_BATCH");
    }
}
