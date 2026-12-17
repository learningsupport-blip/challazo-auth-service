package com.challazo.auth.product;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ProductRepository extends JpaRepository<Product, UUID> {

    Optional<Product> findByNameIgnoreCase(String name);

    Optional<Product> findFirstByCategory(ProductCategory category);

    /**
     * A new row with a given ID (the catalog sync keeps Challazo's IDs). JPA can't persist an
     * entity whose generated ID was set by hand, so this inserts directly; load it afterwards.
     */
    @Modifying(flushAutomatically = true)
    @Query(value = "INSERT INTO products (id, name, category) VALUES (:id, :name, :category)", nativeQuery = true)
    void insertWithId(@Param("id") UUID id, @Param("name") String name, @Param("category") String category);
}
