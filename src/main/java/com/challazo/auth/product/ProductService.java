package com.challazo.auth.product;

import java.util.Comparator;
import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.challazo.auth.catalog.CatalogIds;
import com.challazo.auth.common.AppException;
import com.challazo.auth.product.dto.ProductCreateRequest;
import com.challazo.auth.product.dto.ProductResponse;
import com.challazo.auth.product.dto.ProductUpdateRequest;
import com.challazo.auth.product.dto.PublicProductResponse;
import com.challazo.auth.user.UserRepository;

/**
 * Product catalogue, managed by admins. Same rules as challazo-backend:
 * <ul>
 *   <li>Exactly one GENERAL product. It can't be deleted, deactivated or change category.</li>
 *   <li>associate_all_niat_campuses is allowed only on a NIAT product.</li>
 *   <li>A product that students use can't be deleted (deactivate it instead) and can't change
 *       category, because the category is copied onto each student.</li>
 * </ul>
 */
@Service
@Transactional(readOnly = true)
public class ProductService {

    /** Active first, then by name ignoring case. */
    private static final Comparator<Product> ADMIN_ORDER = Comparator
            .comparing((Product p) -> !p.isActive())
            .thenComparing(p -> p.getName().toLowerCase());

    private final ProductRepository products;
    private final UserRepository users;

    public ProductService(ProductRepository products, UserRepository users) {
        this.products = products;
        this.users = users;
    }

    /** Every product, including inactive ones and GENERAL. */
    public List<ProductResponse> listAll() {
        return products.findAll().stream().sorted(ADMIN_ORDER).map(ProductResponse::from).toList();
    }

    /** Active products a student can pick on sign-up. GENERAL is never offered. */
    public List<PublicProductResponse> listForSignup() {
        return products.findAll().stream()
                .filter(p -> p.isActive() && p.getCategory() != ProductCategory.GENERAL)
                .sorted(ADMIN_ORDER)
                .map(PublicProductResponse::from)
                .toList();
    }

    @Transactional
    public ProductResponse create(ProductCreateRequest request) {
        String name = request.name().strip();
        boolean associateAll = Boolean.TRUE.equals(request.associateAllNiatCampuses());
        assertNameUnique(name, null);
        assertAssociateRule(request.category(), associateAll);
        if (request.category() == ProductCategory.GENERAL) {
            assertNoOtherGeneral(null);
        }
        Product product = new Product(
                name,
                request.category(),
                associateAll,
                Boolean.TRUE.equals(request.profileVerificationEnabled()),
                !Boolean.FALSE.equals(request.isActive()));
        return ProductResponse.from(products.saveAndFlush(product));
    }

    @Transactional
    public ProductResponse update(UUID id, ProductUpdateRequest request) {
        Product product = require(id);
        ProductCategory oldCategory = product.getCategory();
        String name = request.name() != null ? request.name().strip() : product.getName();
        ProductCategory category = request.category() != null ? request.category() : oldCategory;
        boolean associateAll = request.associateAllNiatCampuses() != null
                ? request.associateAllNiatCampuses()
                : product.isAssociateAllNiatCampuses();
        boolean active = request.isActive() != null ? request.isActive() : product.isActive();

        if (request.name() != null) {
            assertNameUnique(name, id);
        }
        if (category != oldCategory) {
            if (countUsers(id) > 0) {
                throw new AppException(HttpStatus.CONFLICT, "PRODUCT_HAS_USERS",
                        "Students already use this product, so its category cannot change");
            }
            if (oldCategory == ProductCategory.GENERAL) {
                throw new AppException(HttpStatus.CONFLICT, "GENERAL_PRODUCT_LOCKED",
                        "The General product must stay General");
            }
            if (category == ProductCategory.GENERAL) {
                assertNoOtherGeneral(id);
            }
            // Leaving NIAT clears the flag unless the admin sent it explicitly.
            if (category != ProductCategory.NIAT && request.associateAllNiatCampuses() == null) {
                associateAll = false;
            }
        }
        assertAssociateRule(category, associateAll);
        if (oldCategory == ProductCategory.GENERAL && !active) {
            throw new AppException(HttpStatus.CONFLICT, "GENERAL_PRODUCT_LOCKED",
                    "The General product cannot be deactivated");
        }

        product.setName(name);
        product.setCategory(category);
        product.setAssociateAllNiatCampuses(associateAll);
        if (request.profileVerificationEnabled() != null) {
            product.setProfileVerificationEnabled(request.profileVerificationEnabled());
        }
        product.setActive(active);
        return ProductResponse.from(products.saveAndFlush(product));
    }

    @Transactional
    public void delete(UUID id) {
        Product product = require(id);
        if (product.getCategory() == ProductCategory.GENERAL) {
            throw new AppException(HttpStatus.CONFLICT, "GENERAL_PRODUCT_LOCKED",
                    "The General product cannot be deleted");
        }
        if (countUsers(id) > 0) {
            throw new AppException(HttpStatus.CONFLICT, "PRODUCT_HAS_USERS",
                    "Students are registered on this product. Deactivate it instead of deleting.");
        }
        products.delete(product);
    }

    Product require(UUID id) {
        return products.findById(id).orElseThrow(() ->
                new AppException(HttpStatus.NOT_FOUND, "PRODUCT_NOT_FOUND", "Product not found"));
    }

    /** The product a NxtWave student picked at sign-up: it must exist, be active and not be GENERAL. */
    public Product requireSignupProduct(String productId) {
        if (productId == null || productId.isBlank()) {
            throw new AppException(HttpStatus.BAD_REQUEST, "PRODUCT_ID_REQUIRED", "Select your product");
        }
        Product product = require(parseId(productId));
        if (product.getCategory() == ProductCategory.GENERAL) {
            throw new AppException(HttpStatus.BAD_REQUEST, "PRODUCT_NOT_SELECTABLE",
                    "This product cannot be selected at sign-up");
        }
        if (!product.isActive()) {
            throw new AppException(HttpStatus.BAD_REQUEST, "PRODUCT_INACTIVE",
                    "This product is not available for sign-up");
        }
        return product;
    }

    /** The GENERAL product, where students who aren't NxtWave students go. */
    public Product requireGeneralProduct() {
        return products.findFirstByCategory(ProductCategory.GENERAL).orElseThrow(() ->
                new AppException(HttpStatus.NOT_FOUND, "GENERAL_PRODUCT_MISSING",
                        "The General product is missing. Ask an administrator to create it."));
    }

    /** How many users are on this product. */
    long countUsers(UUID productId) {
        return users.countByProductId(productId);
    }

    /** Either ID form: Challazo's 32 hex characters (what synced products use) or a UUID. */
    private static UUID parseId(String value) {
        return CatalogIds.tryParse(value).orElseThrow(() ->
                new AppException(HttpStatus.NOT_FOUND, "PRODUCT_NOT_FOUND", "Product not found"));
    }

    private void assertNameUnique(String name, UUID excludeId) {
        products.findByNameIgnoreCase(name)
                .filter(p -> !p.getId().equals(excludeId))
                .ifPresent(p -> {
                    throw new AppException(HttpStatus.CONFLICT, "PRODUCT_EXISTS",
                            "A product with this name already exists");
                });
    }

    private void assertNoOtherGeneral(UUID excludeId) {
        products.findFirstByCategory(ProductCategory.GENERAL)
                .filter(p -> !p.getId().equals(excludeId))
                .ifPresent(p -> {
                    throw new AppException(HttpStatus.CONFLICT, "GENERAL_PRODUCT_EXISTS",
                            "Only one General product can exist");
                });
    }

    private static void assertAssociateRule(ProductCategory category, boolean associateAll) {
        if (associateAll && category != ProductCategory.NIAT) {
            throw new AppException(HttpStatus.BAD_REQUEST, "ASSOCIATE_ALL_NIAT_ONLY",
                    "Associate all NIAT campuses is allowed only for NIAT products");
        }
    }
}
