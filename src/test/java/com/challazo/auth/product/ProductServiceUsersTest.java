package com.challazo.auth.product;

import static com.challazo.auth.product.ProductServiceTest.assertError;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import com.challazo.auth.product.dto.ProductUpdateRequest;

/**
 * The "product has users" rules. The users table comes in a later phase, so the user
 * count is faked here by overriding {@link ProductService#countUsers}.
 */
class ProductServiceUsersTest {

    private final ProductRepository repository = mock(ProductRepository.class);
    private final ProductService service = new ProductService(repository) {
        @Override
        long countUsers(UUID productId) {
            return 3;
        }
    };

    @Test
    void productWithUsersCannotBeDeleted() {
        Product product = new Product("NxtWave Academy", ProductCategory.NON_NIAT, false, false, true);
        UUID id = UUID.randomUUID();
        when(repository.findById(id)).thenReturn(Optional.of(product));

        assertError(() -> service.delete(id), HttpStatus.CONFLICT, "PRODUCT_HAS_USERS");
        verify(repository, never()).delete(product);
    }

    @Test
    void productWithUsersCannotChangeCategory() {
        Product product = new Product("NIAT", ProductCategory.NIAT, true, false, true);
        UUID id = UUID.randomUUID();
        when(repository.findById(id)).thenReturn(Optional.of(product));

        assertError(() -> service.update(id, new ProductUpdateRequest(null, ProductCategory.NON_NIAT, null, null, null)),
                HttpStatus.CONFLICT, "PRODUCT_HAS_USERS");
    }
}
