package com.challazo.auth.product.dto;

import java.util.UUID;

import com.challazo.auth.product.Product;
import com.challazo.auth.product.ProductCategory;

/** A product option on the sign-up page. */
public record PublicProductResponse(UUID id, String name, ProductCategory category) {

    public static PublicProductResponse from(Product p) {
        return new PublicProductResponse(p.getId(), p.getName(), p.getCategory());
    }
}
