package com.challazo.auth.product;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;

import com.challazo.auth.TestcontainersConfiguration;
import com.challazo.auth.common.AppException;
import com.challazo.auth.product.dto.ProductCreateRequest;
import com.challazo.auth.product.dto.ProductResponse;
import com.challazo.auth.product.dto.ProductUpdateRequest;
import com.challazo.auth.product.dto.PublicProductResponse;

/** ProductService against real PostgreSQL (seeded with NIAT, NxtWave Academy, NxtWave Launchpad, General). */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
class ProductServiceTest {

    @Autowired
    ProductService service;

    @Autowired
    ProductRepository repository;

    @Test
    void signupListHasActiveNonGeneralProducts() {
        UUID academy = idOf("NxtWave Academy");
        service.update(academy, new ProductUpdateRequest(null, null, null, null, false));

        assertThat(service.listForSignup()).extracting(PublicProductResponse::name)
                .containsExactly("NIAT", "NxtWave Launchpad");
    }

    @Test
    void adminListHasEverythingActiveFirstThenByName() {
        service.update(idOf("NIAT"), new ProductUpdateRequest(null, null, null, null, false));

        assertThat(service.listAll()).extracting(ProductResponse::name)
                .containsExactly("General", "NxtWave Academy", "NxtWave Launchpad", "NIAT");
    }

    @Test
    void createsWithDefaultsAndTrimmedName() {
        ProductResponse created = service.create(new ProductCreateRequest("  NxtWave Intensive ", ProductCategory.NON_NIAT,
                null, null, null));

        assertThat(created.id()).isNotNull();
        assertThat(created.name()).isEqualTo("NxtWave Intensive");
        assertThat(created.associateAllNiatCampuses()).isFalse();
        assertThat(created.profileVerificationEnabled()).isFalse();
        assertThat(created.isActive()).isTrue();
        assertThat(created.createdAt()).isNotNull();
        assertThat(created.createdAt().getOffset().getTotalSeconds()).isEqualTo(5 * 3600 + 30 * 60);
        assertThat(repository.findById(created.id())).isPresent();
    }

    @Test
    void nameMustBeUniqueIgnoringCase() {
        assertError(() -> service.create(new ProductCreateRequest("niat", ProductCategory.NIAT, null, null, null)),
                HttpStatus.CONFLICT, "PRODUCT_EXISTS");
        assertError(() -> service.update(idOf("NxtWave Academy"),
                new ProductUpdateRequest("nxtwave launchpad", null, null, null, null)),
                HttpStatus.CONFLICT, "PRODUCT_EXISTS");
    }

    @Test
    void renamingToItsOwnNameInOtherCaseIsAllowed() {
        ProductResponse updated = service.update(idOf("NIAT"), new ProductUpdateRequest("Niat", null, null, null, null));
        assertThat(updated.name()).isEqualTo("Niat");
    }

    @Test
    void onlyOneGeneralProduct() {
        assertError(() -> service.create(new ProductCreateRequest("Open", ProductCategory.GENERAL, null, null, null)),
                HttpStatus.CONFLICT, "GENERAL_PRODUCT_EXISTS");
        assertError(() -> service.update(idOf("NxtWave Academy"),
                new ProductUpdateRequest(null, ProductCategory.GENERAL, null, null, null)),
                HttpStatus.CONFLICT, "GENERAL_PRODUCT_EXISTS");
    }

    @Test
    void associateAllNiatCampusesOnlyForNiat() {
        assertError(() -> service.create(new ProductCreateRequest("X", ProductCategory.NON_NIAT, true, null, null)),
                HttpStatus.BAD_REQUEST, "ASSOCIATE_ALL_NIAT_ONLY");
        assertError(() -> service.update(idOf("NxtWave Academy"), new ProductUpdateRequest(null, null, true, null, null)),
                HttpStatus.BAD_REQUEST, "ASSOCIATE_ALL_NIAT_ONLY");
        assertError(() -> service.update(idOf("NIAT"),
                new ProductUpdateRequest(null, ProductCategory.NON_NIAT, true, null, null)),
                HttpStatus.BAD_REQUEST, "ASSOCIATE_ALL_NIAT_ONLY");
    }

    @Test
    void leavingNiatClearsAssociateAllFlag() {
        ProductResponse updated = service.update(idOf("NIAT"),
                new ProductUpdateRequest(null, ProductCategory.NON_NIAT, null, null, null));
        assertThat(updated.category()).isEqualTo(ProductCategory.NON_NIAT);
        assertThat(updated.associateAllNiatCampuses()).isFalse();
    }

    @Test
    void generalProductIsLocked() {
        UUID general = idOf("General");
        assertError(() -> service.update(general, new ProductUpdateRequest(null, null, null, null, false)),
                HttpStatus.CONFLICT, "GENERAL_PRODUCT_LOCKED");
        assertError(() -> service.update(general, new ProductUpdateRequest(null, ProductCategory.NON_NIAT, null, null, null)),
                HttpStatus.CONFLICT, "GENERAL_PRODUCT_LOCKED");
        assertError(() -> service.delete(general), HttpStatus.CONFLICT, "GENERAL_PRODUCT_LOCKED");
    }

    @Test
    void generalProductCanBeRenamed() {
        assertThat(service.update(idOf("General"), new ProductUpdateRequest("Open", null, null, null, null)).name())
                .isEqualTo("Open");
    }

    @Test
    void emptyUpdateChangesNothing() {
        ProductResponse before = ProductResponse.from(repository.findById(idOf("NIAT")).orElseThrow());
        ProductResponse after = service.update(before.id(), new ProductUpdateRequest(null, null, null, null, null));
        assertThat(after.name()).isEqualTo(before.name());
        assertThat(after.category()).isEqualTo(before.category());
        assertThat(after.associateAllNiatCampuses()).isTrue();
        assertThat(after.isActive()).isTrue();
    }

    @Test
    void deletesAProductWithoutUsers() {
        UUID academy = idOf("NxtWave Academy");
        service.delete(academy);
        assertThat(repository.findById(academy)).isEmpty();
    }

    @Test
    void unknownProductIs404() {
        UUID missing = UUID.randomUUID();
        assertError(() -> service.update(missing, new ProductUpdateRequest("X", null, null, null, null)),
                HttpStatus.NOT_FOUND, "PRODUCT_NOT_FOUND");
        assertError(() -> service.delete(missing), HttpStatus.NOT_FOUND, "PRODUCT_NOT_FOUND");
    }

    private UUID idOf(String name) {
        return repository.findByNameIgnoreCase(name).orElseThrow().getId();
    }

    static void assertError(Runnable call, HttpStatus status, String code) {
        assertThatThrownBy(call::run)
                .isInstanceOfSatisfying(AppException.class, e -> {
                    assertThat(e.getStatus()).isEqualTo(status);
                    assertThat(e.getCode()).isEqualTo(code);
                });
    }
}
