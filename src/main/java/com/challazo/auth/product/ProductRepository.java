package com.challazo.auth.product;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface ProductRepository extends JpaRepository<Product, UUID> {

    Optional<Product> findByNameIgnoreCase(String name);

    Optional<Product> findFirstByCategory(ProductCategory category);
}
