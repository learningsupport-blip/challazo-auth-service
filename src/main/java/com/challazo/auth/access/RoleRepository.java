package com.challazo.auth.access;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface RoleRepository extends JpaRepository<Role, String> {

    /**
     * Gives a role a new key (its id). The database cascades the change to its users and
     * permissions. Clears the session so nothing stale is written back.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = "UPDATE roles SET id = :newId, key = :newId WHERE id = :oldId", nativeQuery = true)
    int rekey(@Param("oldId") String oldId, @Param("newId") String newId);
}
