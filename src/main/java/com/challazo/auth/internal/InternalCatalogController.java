package com.challazo.auth.internal;

import java.util.function.Supplier;

import jakarta.validation.Valid;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.challazo.auth.campus.dto.BatchResponse;
import com.challazo.auth.campus.dto.UniversityResponse;
import com.challazo.auth.catalog.CatalogSyncService;
import com.challazo.auth.catalog.dto.CatalogBatch;
import com.challazo.auth.catalog.dto.CatalogDeleteResponse;
import com.challazo.auth.catalog.dto.CatalogProduct;
import com.challazo.auth.catalog.dto.CatalogSyncRequest;
import com.challazo.auth.catalog.dto.CatalogSyncResponse;
import com.challazo.auth.catalog.dto.CatalogUniversity;
import com.challazo.auth.common.AppException;
import com.challazo.auth.product.dto.ProductResponse;

/**
 * Catalog sync from Challazo (challazo-backend). Same X-Internal-Secret as /internal/users.
 * IDs are Challazo's: 32 hex characters, with or without hyphens.
 *
 * PUT    /internal/catalog/products/{id}       create or update with this ID
 * DELETE /internal/catalog/products/{id}       delete, or mark inactive while users use it
 * PUT    /internal/catalog/universities/{id}   same for universities
 * DELETE /internal/catalog/universities/{id}
 * PUT    /internal/catalog/batches/{id}        same for batches
 * DELETE /internal/catalog/batches/{id}
 * POST   /internal/catalog/sync                the whole catalog; missing rows are removed
 */
@RestController
@RequestMapping("/internal/catalog")
public class InternalCatalogController {

    private final InternalSecretCheck secretCheck;
    private final CatalogSyncService sync;

    public InternalCatalogController(InternalSecretCheck secretCheck, CatalogSyncService sync) {
        this.secretCheck = secretCheck;
        this.sync = sync;
    }

    @PutMapping("/products/{id}")
    public ProductResponse putProduct(@RequestHeader(value = InternalSecretCheck.HEADER, required = false) String secret,
            @PathVariable String id, @Valid @RequestBody CatalogProduct body) {
        secretCheck.check(secret);
        return run(() -> sync.putProduct(id, body));
    }

    @DeleteMapping("/products/{id}")
    public CatalogDeleteResponse deleteProduct(
            @RequestHeader(value = InternalSecretCheck.HEADER, required = false) String secret,
            @PathVariable String id) {
        secretCheck.check(secret);
        return run(() -> sync.deleteProduct(id));
    }

    @PutMapping("/universities/{id}")
    public UniversityResponse putUniversity(
            @RequestHeader(value = InternalSecretCheck.HEADER, required = false) String secret,
            @PathVariable String id, @Valid @RequestBody CatalogUniversity body) {
        secretCheck.check(secret);
        return run(() -> sync.putUniversity(id, body));
    }

    @DeleteMapping("/universities/{id}")
    public CatalogDeleteResponse deleteUniversity(
            @RequestHeader(value = InternalSecretCheck.HEADER, required = false) String secret,
            @PathVariable String id) {
        secretCheck.check(secret);
        return run(() -> sync.deleteUniversity(id));
    }

    @PutMapping("/batches/{id}")
    public BatchResponse putBatch(@RequestHeader(value = InternalSecretCheck.HEADER, required = false) String secret,
            @PathVariable String id, @Valid @RequestBody CatalogBatch body) {
        secretCheck.check(secret);
        return run(() -> sync.putBatch(id, body));
    }

    @DeleteMapping("/batches/{id}")
    public CatalogDeleteResponse deleteBatch(
            @RequestHeader(value = InternalSecretCheck.HEADER, required = false) String secret,
            @PathVariable String id) {
        secretCheck.check(secret);
        return run(() -> sync.deleteBatch(id));
    }

    @PostMapping("/sync")
    public CatalogSyncResponse syncAll(@RequestHeader(value = InternalSecretCheck.HEADER, required = false) String secret,
            @Valid @RequestBody CatalogSyncRequest body) {
        secretCheck.check(secret);
        return run(() -> sync.sync(body));
    }

    /**
     * A clash the service does not resolve itself (for example two items in one request that
     * swap names) reaches the database as a constraint error: 409 instead of 500. The
     * transaction is rolled back, so nothing changed.
     */
    private static <T> T run(Supplier<T> action) {
        try {
            return action.get();
        } catch (DataIntegrityViolationException e) {
            throw new AppException(HttpStatus.CONFLICT, "CATALOG_CONFLICT",
                    "The catalog data clashes with what is stored here (a duplicate name or a broken link). "
                            + "Nothing was changed.");
        }
    }
}
