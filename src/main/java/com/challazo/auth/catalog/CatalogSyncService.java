package com.challazo.auth.catalog;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.challazo.auth.campus.Batch;
import com.challazo.auth.campus.BatchRepository;
import com.challazo.auth.campus.CollegeType;
import com.challazo.auth.campus.University;
import com.challazo.auth.campus.UniversityRepository;
import com.challazo.auth.campus.dto.BatchResponse;
import com.challazo.auth.campus.dto.UniversityResponse;
import com.challazo.auth.catalog.dto.CatalogBatch;
import com.challazo.auth.catalog.dto.CatalogDeleteResponse;
import com.challazo.auth.catalog.dto.CatalogProduct;
import com.challazo.auth.catalog.dto.CatalogSyncRequest;
import com.challazo.auth.catalog.dto.CatalogSyncResponse;
import com.challazo.auth.catalog.dto.CatalogUniversity;
import com.challazo.auth.common.AppException;
import com.challazo.auth.product.Product;
import com.challazo.auth.product.ProductCategory;
import com.challazo.auth.product.ProductRepository;
import com.challazo.auth.product.dto.ProductResponse;
import com.challazo.auth.user.UserRepository;

/**
 * Keeps products, universities and batches the same as Challazo (challazo-backend, Firestore),
 * with Challazo's IDs.
 *
 * <ul>
 *   <li>Upsert: create or update the row with exactly that ID.</li>
 *   <li>A row here with the same name (products), name + location (universities) or name within
 *       the university (batches) but another ID is replaced when no user uses it, so Challazo's ID
 *       takes its place. The seeded default products are the usual case. When users use it, the
 *       request fails with 409 CATALOG_ID_CONFLICT and nothing changes. Except for a seeded
 *       default product (NIAT, NxtWave Academy, NxtWave Launchpad, General): its users move to
 *       Challazo's product of the same name, then the seeded row is removed.</li>
 *   <li>Remove: delete when no user uses the row, otherwise mark it inactive.</li>
 * </ul>
 *
 * Challazo's own rules (one GENERAL product, unique names, ...) are not checked again here.
 * Its data is taken as it is, apart from what the schema needs.
 */
@Service
@Transactional
public class CatalogSyncService {

    static final String DELETED = "deleted";
    static final String DEACTIVATED = "deactivated";

    /** The default products V3 seeds (lower case), the same as challazo-backend seeds. */
    static final Set<String> SEEDED_PRODUCTS = Set.of("niat", "nxtwave academy", "nxtwave launchpad", "general");

    private final ProductRepository products;
    private final UniversityRepository universities;
    private final BatchRepository batches;
    private final UserRepository users;

    public CatalogSyncService(ProductRepository products, UniversityRepository universities,
            BatchRepository batches, UserRepository users) {
        this.products = products;
        this.universities = universities;
        this.batches = batches;
        this.users = users;
    }

    // ----- single items ----------------------------------------------------

    public ProductResponse putProduct(String rawId, CatalogProduct body) {
        UUID id = pathId(rawId, body.id());
        return ProductResponse.from(upsertProduct(id, body, new Tally()));
    }

    public UniversityResponse putUniversity(String rawId, CatalogUniversity body) {
        UUID id = pathId(rawId, body.id());
        return UniversityResponse.from(upsertUniversity(id, body, new Tally()));
    }

    public BatchResponse putBatch(String rawId, CatalogBatch body) {
        UUID id = pathId(rawId, body.id());
        return BatchResponse.from(upsertBatch(id, body, new Tally()));
    }

    public CatalogDeleteResponse deleteProduct(String rawId) {
        UUID id = CatalogIds.parse(rawId, "id");
        Product product = products.findById(id).orElseThrow(() ->
                new AppException(HttpStatus.NOT_FOUND, "PRODUCT_NOT_FOUND", "Product not found"));
        return new CatalogDeleteResponse(id, removeProduct(product));
    }

    public CatalogDeleteResponse deleteUniversity(String rawId) {
        UUID id = CatalogIds.parse(rawId, "id");
        University university = universities.findById(id).orElseThrow(() ->
                new AppException(HttpStatus.NOT_FOUND, "UNKNOWN_UNIVERSITY", "University not found"));
        return new CatalogDeleteResponse(id, removeUniversity(university));
    }

    public CatalogDeleteResponse deleteBatch(String rawId) {
        UUID id = CatalogIds.parse(rawId, "id");
        Batch batch = batches.findById(id).orElseThrow(() ->
                new AppException(HttpStatus.NOT_FOUND, "UNKNOWN_BATCH", "Batch not found"));
        return new CatalogDeleteResponse(id, removeBatch(batch));
    }

    // ----- full sync -------------------------------------------------------

    /**
     * Upserts everything in the request, then removes what is missing from it. Universities go
     * first so batches can point at them. One transaction: on any error nothing changes.
     */
    public CatalogSyncResponse sync(CatalogSyncRequest request) {
        List<UUID> universityIds = ids(request.universities().stream().map(CatalogUniversity::id).toList(),
                "universities");
        List<UUID> batchIds = ids(request.batches().stream().map(CatalogBatch::id).toList(), "batches");
        List<UUID> productIds = ids(request.products().stream().map(CatalogProduct::id).toList(), "products");

        Set<UUID> knownUniversities = new HashSet<>(universityIds);
        for (int i = 0; i < request.batches().size(); i++) {
            String field = "batches[" + i + "].university_id";
            UUID universityId = CatalogIds.parse(request.batches().get(i).universityId(), field);
            if (!knownUniversities.contains(universityId)) {
                throw AppException.validation(field + ": University " + CatalogIds.hex(universityId)
                        + " is not in the universities list");
            }
        }

        Tally universityTally = new Tally();
        Tally batchTally = new Tally();
        Tally productTally = new Tally();
        for (int i = 0; i < universityIds.size(); i++) {
            upsertUniversity(universityIds.get(i), request.universities().get(i), universityTally);
        }
        for (int i = 0; i < batchIds.size(); i++) {
            upsertBatch(batchIds.get(i), request.batches().get(i), batchTally);
        }
        for (int i = 0; i < productIds.size(); i++) {
            upsertProduct(productIds.get(i), request.products().get(i), productTally);
        }

        // Batches before universities: removing a university also removes its batches.
        Set<UUID> keepBatches = new HashSet<>(batchIds);
        for (Batch batch : batches.findAll()) {
            if (!keepBatches.contains(batch.getId())) {
                boolean wasActive = batch.isActive();
                batchTally.removed(wasActive, removeBatch(batch));
            }
        }
        for (University university : universities.findAll()) {
            if (!knownUniversities.contains(university.getId())) {
                boolean wasActive = university.isActive();
                universityTally.removed(wasActive, removeUniversity(university));
            }
        }
        Set<UUID> keepProducts = new HashSet<>(productIds);
        for (Product product : products.findAll()) {
            if (!keepProducts.contains(product.getId())) {
                boolean wasActive = product.isActive();
                productTally.removed(wasActive, removeProduct(product));
            }
        }
        return new CatalogSyncResponse(productTally.counts(), universityTally.counts(), batchTally.counts());
    }

    // ----- upserts ---------------------------------------------------------

    private Product upsertProduct(UUID id, CatalogProduct body, Tally tally) {
        String name = body.name().strip();
        ProductCategory category = category(body.category());
        // Users of a seeded product with the same name move to Challazo's product below.
        List<UUID> usersToMove = new ArrayList<>();
        products.findByNameIgnoreCase(name)
                .filter(other -> !other.getId().equals(id))
                .ifPresent(other -> usersToMove.addAll(takeOverSeeded(other, id, category, tally)));
        if (category == ProductCategory.GENERAL) {
            // The schema allows one GENERAL product. One under another name is a clash without a
            // same-name Challazo product, so its users are not moved.
            products.findFirstByCategory(ProductCategory.GENERAL)
                    .filter(other -> !other.getId().equals(id))
                    .ifPresent(other -> replaceProduct(other, id,
                            "category GENERAL (\"" + other.getName() + "\")", tally));
        }

        Product product = products.findById(id).orElse(null);
        if (product == null) {
            products.insertWithId(id, name, category.name());
            product = products.findById(id).orElseThrow();
            tally.created++;
        } else {
            tally.updated++;
        }
        product.setName(name);
        product.setCategory(category);
        // The schema allows the flag only on NIAT products.
        product.setAssociateAllNiatCampuses(
                Boolean.TRUE.equals(body.associateAllNiatCampuses()) && category == ProductCategory.NIAT);
        product.setProfileVerificationEnabled(Boolean.TRUE.equals(body.profileVerificationEnabled()));
        product.setActive(!Boolean.FALSE.equals(body.isActive()));
        Product saved = products.saveAndFlush(product);
        if (!usersToMove.isEmpty()) {
            tally.usersMoved += users.assignProduct(usersToMove, id);
        }
        return saved;
    }

    private University upsertUniversity(UUID id, CatalogUniversity body, Tally tally) {
        String name = body.name().strip();
        String location = body.location().strip();
        CollegeType collegeType = collegeType(body.collegeType());
        universities.findByNameIgnoreCaseAndLocationIgnoreCase(name, location)
                .filter(other -> !other.getId().equals(id))
                .ifPresent(other -> replaceUniversity(other, id, tally));

        University university = universities.findById(id).orElse(null);
        if (university == null) {
            universities.insertWithId(id, name, location);
            university = universities.findById(id).orElseThrow();
            tally.created++;
        } else {
            tally.updated++;
        }
        university.setName(name);
        university.setLocation(location);
        university.setCollegeType(collegeType);
        // The headcount is kept only for NIAT campuses, the same as challazo-backend.
        university.setTotalStudents(collegeType == CollegeType.NIAT ? headcount(body.totalStudents()) : null);
        university.setActive(!Boolean.FALSE.equals(body.isActive()));
        return universities.saveAndFlush(university);
    }

    private Batch upsertBatch(UUID id, CatalogBatch body, Tally tally) {
        UUID universityId = CatalogIds.parse(body.universityId(), "university_id");
        University university = universities.findById(universityId).orElseThrow(() ->
                new AppException(HttpStatus.UNPROCESSABLE_CONTENT, "UNKNOWN_UNIVERSITY",
                        "Batch " + CatalogIds.hex(id) + " belongs to university " + CatalogIds.hex(universityId)
                                + ", which is not here yet. Sync the university first."));
        String name = body.name().strip();
        batches.findByUniversityIdAndNameIgnoreCase(universityId, name)
                .filter(other -> !other.getId().equals(id))
                .ifPresent(other -> replaceBatch(other, id, tally));

        Batch batch = batches.findById(id).orElse(null);
        if (batch == null) {
            batches.insertWithId(id, universityId, name);
            batch = batches.findById(id).orElseThrow();
            tally.created++;
        } else {
            tally.updated++;
            if (!batch.getUniversity().getId().equals(universityId)) {
                if (users.countByBatchId(id) > 0) {
                    throw new AppException(HttpStatus.CONFLICT, "BATCH_HAS_USERS",
                            "Students are in batch \"" + batch.getName() + "\" (" + CatalogIds.hex(id)
                                    + "), so it cannot move to another university");
                }
                batch.setUniversity(university);
            }
        }
        batch.setName(name);
        batch.setTotalStudents(headcount(body.totalStudents()));
        batch.setActive(!Boolean.FALSE.equals(body.isActive()));
        return batches.saveAndFlush(batch);
    }

    // ----- same name, other ID ---------------------------------------------

    /**
     * A product here with the same name as Challazo's. When it is one of the seeded defaults with
     * the same category, its users are taken off it and it is deleted; the caller puts them on
     * Challazo's product once that exists. The unique name (and single GENERAL) indexes don't allow
     * both rows at once, hence this order. Everything is one transaction, so nobody sees the gap.
     * Any other product with users is a 409, as before.
     */
    private List<UUID> takeOverSeeded(Product other, UUID challazoId, ProductCategory category, Tally tally) {
        String what = "name \"" + other.getName() + "\"";
        boolean seeded = SEEDED_PRODUCTS.contains(other.getName().strip().toLowerCase(Locale.ROOT));
        if (!seeded || users.countByProductId(other.getId()) == 0) {
            replaceProduct(other, challazoId, what, tally);
            return List.of();
        }
        if (other.getCategory() != category) {
            throw new AppException(HttpStatus.CONFLICT, "CATALOG_ID_CONFLICT",
                    "Product \"" + other.getName() + "\" here is " + other.getCategory() + " but Challazo's ("
                            + CatalogIds.hex(challazoId) + ") is " + category
                            + ", so its users cannot be moved to it. Make the categories match in Challazo.");
        }
        List<UUID> moved = users.findIdsByProductId(other.getId());
        users.clearProduct(other.getId());
        products.deleteById(other.getId());
        products.flush();
        tally.replaced++;
        return moved;
    }

    private void replaceProduct(Product other, UUID challazoId, String what, Tally tally) {
        long used = users.countByProductId(other.getId());
        if (used > 0) {
            throw idConflict("Product", what, other.getId(), challazoId, used);
        }
        products.delete(other);
        products.flush();
        tally.replaced++;
    }

    private void replaceUniversity(University other, UUID challazoId, Tally tally) {
        long used = users.countByUniversityId(other.getId());
        if (used > 0) {
            throw idConflict("University", "name \"" + other.getDisplayLabel() + "\"", other.getId(), challazoId, used);
        }
        UUID otherId = other.getId();
        batches.deleteByUniversityId(otherId);
        universities.deleteById(otherId);
        universities.flush();
        tally.replaced++;
    }

    private void replaceBatch(Batch other, UUID challazoId, Tally tally) {
        long used = users.countByBatchId(other.getId());
        if (used > 0) {
            throw idConflict("Batch", "name \"" + other.getName() + "\" in the same university", other.getId(),
                    challazoId, used);
        }
        batches.delete(other);
        batches.flush();
        tally.replaced++;
    }

    private static AppException idConflict(String kind, String what, UUID localId, UUID challazoId, long used) {
        return new AppException(HttpStatus.CONFLICT, "CATALOG_ID_CONFLICT",
                kind + " with " + what + " already exists here with ID " + CatalogIds.hex(localId)
                        + ", and " + used + (used == 1 ? " user uses" : " users use")
                        + " it, so it cannot be replaced by Challazo's ID " + CatalogIds.hex(challazoId)
                        + ". Rename one of them, or move those users first.");
    }

    // ----- removal ---------------------------------------------------------

    private String removeProduct(Product product) {
        if (users.countByProductId(product.getId()) > 0) {
            product.setActive(false);
            products.saveAndFlush(product);
            return DEACTIVATED;
        }
        products.delete(product);
        products.flush();
        return DELETED;
    }

    /** Batch users always have the university too, so this also covers its batches. */
    private String removeUniversity(University university) {
        if (users.countByUniversityId(university.getId()) > 0) {
            university.setActive(false);
            universities.saveAndFlush(university);
            return DEACTIVATED;
        }
        UUID id = university.getId();
        batches.deleteByUniversityId(id);
        universities.deleteById(id);
        universities.flush();
        return DELETED;
    }

    private String removeBatch(Batch batch) {
        if (users.countByBatchId(batch.getId()) > 0) {
            batch.setActive(false);
            batches.saveAndFlush(batch);
            return DEACTIVATED;
        }
        batches.delete(batch);
        batches.flush();
        return DELETED;
    }

    // ----- input -----------------------------------------------------------

    /** The path ID. A body id, when sent, must be the same ID. */
    private static UUID pathId(String rawId, String bodyId) {
        UUID id = CatalogIds.parse(rawId, "id");
        if (bodyId != null && !bodyId.isBlank() && !CatalogIds.parse(bodyId, "id").equals(id)) {
            throw AppException.validation("id: The id in the body does not match the id in the URL");
        }
        return id;
    }

    /** Every item's id, parsed. Missing or repeated ids are a 422. */
    private static List<UUID> ids(List<String> raw, String list) {
        Set<UUID> seen = new HashSet<>();
        List<UUID> ids = new ArrayList<>(raw.size());
        for (int i = 0; i < raw.size(); i++) {
            String field = list + "[" + i + "].id";
            UUID id = CatalogIds.parse(raw.get(i), field);
            if (!seen.add(id)) {
                throw AppException.validation(field + ": ID " + CatalogIds.hex(id) + " appears more than once");
            }
            ids.add(id);
        }
        return ids;
    }

    private static ProductCategory category(String raw) {
        String value = raw == null ? "" : raw.strip().toUpperCase(Locale.ROOT);
        try {
            return ProductCategory.valueOf(value);
        } catch (IllegalArgumentException e) {
            throw AppException.validation("category: Category must be NIAT, NON_NIAT or GENERAL");
        }
    }

    /** challazo-backend's normalize_college_type: "Non NIAT", otherwise NIAT. */
    private static CollegeType collegeType(String raw) {
        return raw != null && raw.strip().equals(CollegeType.NON_NIAT.label()) ? CollegeType.NON_NIAT : CollegeType.NIAT;
    }

    /** challazo-backend's _stored_total_students: a count of 1 or more, otherwise unset. */
    private static Integer headcount(Integer value) {
        return value == null || value < 1 ? null : value;
    }

    /** Counts for one kind during a sync. */
    private static final class Tally {
        int created;
        int updated;
        int replaced;
        int deleted;
        int deactivated;
        int usersMoved;

        /** A row that was already inactive and is still used is not counted again. */
        void removed(boolean wasActive, String result) {
            if (DELETED.equals(result)) {
                deleted++;
            } else if (wasActive) {
                deactivated++;
            }
        }

        CatalogSyncResponse.Counts counts() {
            return new CatalogSyncResponse.Counts(created, updated, replaced, deleted, deactivated, usersMoved);
        }
    }
}
