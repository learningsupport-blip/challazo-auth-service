package com.challazo.auth.campus;

import java.util.Comparator;
import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.challazo.auth.campus.dto.BatchCreateRequest;
import com.challazo.auth.campus.dto.BatchResponse;
import com.challazo.auth.campus.dto.BatchUpdateRequest;
import com.challazo.auth.common.AppException;

/** Batches. Each belongs to one university; the name is unique within it (case ignored). */
@Service
@Transactional(readOnly = true)
public class BatchService {

    private final BatchRepository batches;
    private final UniversityService universities;

    public BatchService(BatchRepository batches, UniversityService universities) {
        this.batches = batches;
        this.universities = universities;
    }

    /** This university's active batches, by name. 404 UNKNOWN_UNIVERSITY for an unknown university. */
    public List<BatchResponse> list(UUID universityId) {
        universities.require(universityId);
        return batches.findByUniversityId(universityId).stream()
                .filter(Batch::isActive)
                .sorted(Comparator.comparing((Batch b) -> b.getName().toLowerCase()))
                .map(BatchResponse::from)
                .toList();
    }

    @Transactional
    public BatchResponse create(UUID universityId, BatchCreateRequest request, UUID createdBy) {
        University university = universities.require(universityId);
        String name = request.name().strip();
        assertNameUnique(universityId, name, null);
        Batch batch = new Batch(university, name, request.totalStudents(), createdBy);
        return BatchResponse.from(batches.saveAndFlush(batch));
    }

    @Transactional
    public BatchResponse update(UUID universityId, UUID batchId, BatchUpdateRequest request) {
        Batch batch = requireForUniversity(batchId, universityId);
        String name = request.name().strip();
        assertNameUnique(universityId, name, batchId);
        batch.setName(name);
        if (request.totalStudents() != null) {
            batch.setTotalStudents(request.totalStudents());
        }
        return BatchResponse.from(batches.saveAndFlush(batch));
    }

    /** 404 UNKNOWN_BATCH when the batch doesn't exist or belongs to another university. */
    @Transactional
    public void delete(UUID universityId, UUID batchId) {
        Batch batch = batches.findById(batchId)
                .filter(b -> b.getUniversity().getId().equals(universityId))
                .orElseThrow(BatchService::unknownBatch);
        batches.delete(batch);
    }

    /**
     * The batch, which must belong to this university: 404 UNKNOWN_BATCH, or
     * 409 BATCH_UNIVERSITY_MISMATCH. Profile completion uses the same check later.
     */
    public Batch requireForUniversity(UUID batchId, UUID universityId) {
        Batch batch = batches.findById(batchId).orElseThrow(BatchService::unknownBatch);
        if (!batch.getUniversity().getId().equals(universityId)) {
            throw new AppException(HttpStatus.CONFLICT, "BATCH_UNIVERSITY_MISMATCH",
                    "This batch does not belong to the selected university");
        }
        return batch;
    }

    private void assertNameUnique(UUID universityId, String name, UUID excludeId) {
        batches.findByUniversityIdAndNameIgnoreCase(universityId, name)
                .filter(b -> !b.getId().equals(excludeId))
                .ifPresent(b -> {
                    throw new AppException(HttpStatus.CONFLICT, "BATCH_EXISTS",
                            "This university already has a batch with that name");
                });
    }

    private static AppException unknownBatch() {
        return new AppException(HttpStatus.NOT_FOUND, "UNKNOWN_BATCH", "Batch not found");
    }
}
