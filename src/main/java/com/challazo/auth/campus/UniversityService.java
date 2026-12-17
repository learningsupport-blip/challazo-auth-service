package com.challazo.auth.campus;

import java.util.Comparator;
import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.challazo.auth.campus.dto.UniversityCreateRequest;
import com.challazo.auth.campus.dto.UniversityResponse;
import com.challazo.auth.campus.dto.UniversityUpdateRequest;
import com.challazo.auth.common.AppException;

/**
 * NIAT campuses. Name + location is unique (case ignored). total_students is optional and
 * only kept for NIAT campuses. Deleting a university deletes its batches.
 */
@Service
@Transactional(readOnly = true)
public class UniversityService {

    private static final Comparator<University> ORDER = Comparator
            .comparing((University u) -> u.getName().toLowerCase())
            .thenComparing(u -> u.getLocation().toLowerCase());

    private final UniversityRepository universities;
    private final BatchRepository batches;

    public UniversityService(UniversityRepository universities, BatchRepository batches) {
        this.universities = universities;
        this.batches = batches;
    }

    /** Active universities, by name then location. Inactive ones (removed in Challazo, still used) are hidden. */
    public List<UniversityResponse> list() {
        return universities.findAll().stream()
                .filter(University::isActive)
                .sorted(ORDER)
                .map(UniversityResponse::from)
                .toList();
    }

    public UniversityResponse get(UUID id) {
        return UniversityResponse.from(require(id));
    }

    /** The university, or 404 UNKNOWN_UNIVERSITY. */
    public University require(UUID id) {
        return universities.findById(id).orElseThrow(() ->
                new AppException(HttpStatus.NOT_FOUND, "UNKNOWN_UNIVERSITY", "University not found"));
    }

    @Transactional
    public UniversityResponse create(UniversityCreateRequest request, UUID createdBy) {
        String name = request.name().strip();
        String location = request.location().strip();
        CollegeType collegeType = request.collegeType() != null ? request.collegeType() : CollegeType.NIAT;
        if (collegeType != CollegeType.NIAT && request.totalStudents() != null) {
            throw new AppException(HttpStatus.UNPROCESSABLE_CONTENT, "VALIDATION_ERROR",
                    "Total students applies only when college type is NIAT");
        }
        assertUnique(name, location, null);
        University university = new University(name, location, collegeType, request.totalStudents(), createdBy);
        return UniversityResponse.from(universities.saveAndFlush(university));
    }

    @Transactional
    public UniversityResponse update(UUID id, UniversityUpdateRequest request) {
        University university = require(id);
        String name = request.getName() != null ? request.getName().strip() : university.getName();
        String location = request.getLocation() != null ? request.getLocation().strip() : university.getLocation();
        assertUnique(name, location, id);

        CollegeType collegeType = request.getCollegeType() != null ? request.getCollegeType() : university.getCollegeType();
        // Omitted keeps the stored value; an explicit null clears it.
        Integer totalStudents = request.isTotalStudentsSent()
                ? request.getTotalStudents()
                : university.getTotalStudents();
        // The headcount is only kept for NIAT campuses.
        if (collegeType != CollegeType.NIAT) {
            totalStudents = null;
        }

        university.setName(name);
        university.setLocation(location);
        university.setCollegeType(collegeType);
        university.setTotalStudents(totalStudents);
        return UniversityResponse.from(universities.saveAndFlush(university));
    }

    /** Deletes the university and its batches (the database also cascades). */
    @Transactional
    public void delete(UUID id) {
        University university = require(id);
        batches.deleteByUniversityId(id);
        universities.delete(university);
    }

    private void assertUnique(String name, String location, UUID excludeId) {
        universities.findByNameIgnoreCaseAndLocationIgnoreCase(name, location)
                .filter(u -> !u.getId().equals(excludeId))
                .ifPresent(u -> {
                    throw new AppException(HttpStatus.CONFLICT, "UNIVERSITY_EXISTS",
                            "A university with this name and location already exists");
                });
    }
}
