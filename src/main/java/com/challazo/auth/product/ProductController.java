package com.challazo.auth.product;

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

import com.challazo.auth.catalog.CatalogSettings;
import com.challazo.auth.common.MessageResponse;
import com.challazo.auth.product.dto.ProductCreateRequest;
import com.challazo.auth.product.dto.ProductResponse;
import com.challazo.auth.product.dto.ProductUpdateRequest;
import com.challazo.auth.product.dto.PublicProductResponse;
import com.challazo.auth.security.Permissions;

/**
 * GET    /products        public: active products for sign-up (no GENERAL)
 * GET    /products/admin  admin: every product
 * POST   /products        admin: create
 * PATCH  /products/{id}   admin: partial update
 * DELETE /products/{id}   admin: delete (refused while students use it)
 *
 * With CATALOG_MANAGED_EXTERNALLY=true the create, update and delete calls return
 * 409 CATALOG_MANAGED_EXTERNALLY: products then come from Challazo through /internal/catalog.
 */
@RestController
@RequestMapping("/products")
public class ProductController {

    private final ProductService service;
    private final CatalogSettings catalog;

    public ProductController(ProductService service, CatalogSettings catalog) {
        this.service = service;
        this.catalog = catalog;
    }

    @GetMapping
    public List<PublicProductResponse> listForSignup() {
        return service.listForSignup();
    }

    @GetMapping("/admin")
    @PreAuthorize(Permissions.CAN_MANAGE_PRODUCTS)
    public List<ProductResponse> listAll() {
        return service.listAll();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize(Permissions.CAN_MANAGE_PRODUCTS)
    public ProductResponse create(@Valid @RequestBody ProductCreateRequest request) {
        catalog.assertLocallyManaged();
        return service.create(request);
    }

    @PatchMapping("/{id}")
    @PreAuthorize(Permissions.CAN_MANAGE_PRODUCTS)
    public ProductResponse update(@PathVariable UUID id, @Valid @RequestBody ProductUpdateRequest request) {
        catalog.assertLocallyManaged();
        return service.update(id, request);
    }

    @DeleteMapping("/{id}")
    @PreAuthorize(Permissions.CAN_MANAGE_PRODUCTS)
    public MessageResponse delete(@PathVariable UUID id) {
        catalog.assertLocallyManaged();
        service.delete(id);
        return new MessageResponse("Product deleted successfully");
    }
}
