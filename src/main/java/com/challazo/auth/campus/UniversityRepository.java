package com.challazo.auth.campus;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface UniversityRepository extends JpaRepository<University, UUID> {

    Optional<University> findByNameIgnoreCaseAndLocationIgnoreCase(String name, String location);
}
