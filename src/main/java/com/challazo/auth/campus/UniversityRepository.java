package com.challazo.auth.campus;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface UniversityRepository extends JpaRepository<University, UUID> {

    Optional<University> findByNameIgnoreCaseAndLocationIgnoreCase(String name, String location);

    /** A new row with a given ID, for the catalog sync. Load it afterwards. */
    @Modifying(flushAutomatically = true)
    @Query(value = "INSERT INTO universities (id, name, location) VALUES (:id, :name, :location)",
            nativeQuery = true)
    void insertWithId(@Param("id") UUID id, @Param("name") String name, @Param("location") String location);
}
