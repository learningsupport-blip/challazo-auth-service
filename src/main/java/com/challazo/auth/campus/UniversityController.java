package com.challazo.auth.campus;

import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.challazo.auth.campus.dto.BatchCreateRequest;
import com.challazo.auth.campus.dto.BatchResponse;
import com.challazo.auth.campus.dto.BatchUpdateRequest;
import com.challazo.auth.campus.dto.UniversityCreateRequest;
import com.challazo.auth.campus.dto.UniversityResponse;
import com.challazo.auth.campus.dto.UniversityUpdateRequest;
import com.challazo.auth.catalog.CatalogSettings;
import com.challazo.auth.common.MessageResponse;
import com.challazo.auth.security.CurrentUser;
import com.challazo.auth.security.Permissions;

/**
 * GET    /universities                         public: list for the profile dropdown
 * GET    /universities/{id}                    public: one university
 * POST   /universities                         admin: create
 * PATCH  /universities/{id}                    admin: partial update
 * DELETE /universities/{id}                    admin: delete (and its batches)
 * GET    /universities/{id}/batches            public: this university's batches
 * POST   /universities/{id}/batches            admin: create a batch
 * PATCH  /universities/{id}/batches/{batchId}  admin: rename / change strength
 * DELETE /universities/{id}/batches/{batchId}  admin: delete a batch
 *
 * With CATALOG_MANAGED_EXTERNALLY=true every admin call here returns 409 CATALOG_MANAGED_EXTERNALLY:
 * universities and batches then come from Challazo through /internal/catalog. Reads keep working.
 */
@RestController
@RequestMapping("/universities")
public class UniversityController {

    private final UniversityService universities;
    private final BatchService batches;
    private final CatalogSettings catalog;

    public UniversityController(UniversityService universities, BatchService batches, CatalogSettings catalog) {
        this.universities = universities;
        this.batches = batches;
        this.catalog = catalog;
    }

    @GetMapping
    public List<UniversityResponse> list() {
        return universities.list();
    }

    @GetMapping("/{id}")
    public UniversityResponse get(@PathVariable UUID id) {
        return universities.get(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize(Permissions.CAN_MANAGE_UNIVERSITIES)
    public UniversityResponse create(@Valid @RequestBody UniversityCreateRequest request) {
        catalog.assertLocallyManaged();
        return universities.create(request, CurrentUser.idOrNull());
    }

    @PatchMapping("/{id}")
    @PreAuthorize(Permissions.CAN_MANAGE_UNIVERSITIES)
    public UniversityResponse update(@PathVariable UUID id, @Valid @RequestBody UniversityUpdateRequest request) {
        catalog.assertLocallyManaged();
        return universities.update(id, request);
    }

    @DeleteMapping("/{id}")
    @PreAuthorize(Permissions.CAN_MANAGE_UNIVERSITIES)
    public MessageResponse delete(@PathVariable UUID id) {
        catalog.assertLocallyManaged();
        universities.delete(id);
        return new MessageResponse("University deleted successfully");
    }

    @GetMapping("/{id}/batches")
    public List<BatchResponse> listBatches(@PathVariable UUID id) {
        return batches.list(id);
    }

    @PostMapping("/{id}/batches")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize(Permissions.CAN_MANAGE_BATCHES)
    public BatchResponse createBatch(@PathVariable UUID id, @Valid @RequestBody BatchCreateRequest request) {
        catalog.assertLocallyManaged();
        return batches.create(id, request, CurrentUser.idOrNull());
    }

    @PatchMapping("/{id}/batches/{batchId}")
    @PreAuthorize(Permissions.CAN_MANAGE_BATCHES)
    public BatchResponse updateBatch(@PathVariable UUID id, @PathVariable UUID batchId,
            @Valid @RequestBody BatchUpdateRequest request) {
        catalog.assertLocallyManaged();
        return batches.update(id, batchId, request);
    }

    @DeleteMapping("/{id}/batches/{batchId}")
    @PreAuthorize(Permissions.CAN_MANAGE_BATCHES)
    public MessageResponse deleteBatch(@PathVariable UUID id, @PathVariable UUID batchId) {
        catalog.assertLocallyManaged();
        batches.delete(id, batchId);
        return new MessageResponse("Batch deleted successfully");
    }
}
