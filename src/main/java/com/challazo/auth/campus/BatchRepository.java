package com.challazo.auth.campus;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface BatchRepository extends JpaRepository<Batch, UUID> {

    List<Batch> findByUniversityId(UUID universityId);

    Optional<Batch> findByUniversityIdAndNameIgnoreCase(UUID universityId, String name);

    /** Removes the batches from the session as well, so a loaded batch can't block the university delete. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("DELETE FROM Batch b WHERE b.university.id = :universityId")
    int deleteByUniversityId(@Param("universityId") UUID universityId);
}
