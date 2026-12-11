package com.challazo.auth.product;

import static com.challazo.auth.common.AppExceptionAssert.assertError;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import com.challazo.auth.product.dto.ProductUpdateRequest;
import com.challazo.auth.user.UserRepository;

/** The "product has users" rules, with the user count mocked. */
class ProductServiceUsersTest {

    private final ProductRepository repository = mock(ProductRepository.class);
    private final UserRepository users = mock(UserRepository.class);
    private final ProductService service = new ProductService(repository, users);

    @Test
    void productWithUsersCannotBeDeleted() {
        Product product = new Product("NxtWave Academy", ProductCategory.NON_NIAT, false, false, true);
        UUID id = UUID.randomUUID();
        when(repository.findById(id)).thenReturn(Optional.of(product));
        when(users.countByProductId(id)).thenReturn(3L);

        assertError(() -> service.delete(id), HttpStatus.CONFLICT, "PRODUCT_HAS_USERS");
        verify(repository, never()).delete(product);
    }

    @Test
    void productWithUsersCannotChangeCategory() {
        Product product = new Product("NIAT", ProductCategory.NIAT, true, false, true);
        UUID id = UUID.randomUUID();
        when(repository.findById(id)).thenReturn(Optional.of(product));
        when(users.countByProductId(id)).thenReturn(3L);

        assertError(() -> service.update(id, new ProductUpdateRequest(null, ProductCategory.NON_NIAT, null, null, null)),
                HttpStatus.CONFLICT, "PRODUCT_HAS_USERS");
    }
}
