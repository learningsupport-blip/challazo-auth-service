package com.challazo.auth.user;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface UserRepository extends JpaRepository<User, UUID> {

    /** Emails are stored lower-case; pass a lower-case email. */
    Optional<User> findByEmail(String email);

    /** Case-insensitive, even for a row not stored lower-case; uses the lower(email) unique index. */
    @Query("SELECT u FROM User u WHERE lower(u.email) = lower(:email)")
    Optional<User> findByEmailIgnoringCase(@Param("email") String email);

    boolean existsByEmail(String email);

    Optional<User> findByLegacyUid(String legacyUid);

    Optional<User> findByMobileNo(String mobileNo);

    Optional<User> findByNiatId(String niatId);

    Optional<User> findByEmployeeId(String employeeId);

    long countByProductId(UUID productId);

    long countByUniversityId(UUID universityId);

    long countByBatchId(UUID batchId);

    @Query("SELECT u.id FROM User u WHERE u.product.id = :productId")
    List<UUID> findIdsByProductId(@Param("productId") UUID productId);

    /** Catalog sync: take these users off a product that is about to be replaced. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = "UPDATE users SET product_id = NULL WHERE product_id = :productId", nativeQuery = true)
    int clearProduct(@Param("productId") UUID productId);

    /** Catalog sync: put these users on the product that replaced theirs. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = "UPDATE users SET product_id = :productId WHERE id IN (:ids)", nativeQuery = true)
    int assignProduct(@Param("ids") Collection<UUID> ids, @Param("productId") UUID productId);

    /** User import: keep the account's original creation time (created_at isn't updatable through the entity). */
    @Modifying(flushAutomatically = true)
    @Query(value = "UPDATE users SET created_at = :createdAt WHERE id = :id", nativeQuery = true)
    int setCreatedAt(@Param("id") UUID id, @Param("createdAt") java.time.Instant createdAt);

    boolean existsByRole(UserRole role);

    List<User> findByRoleIn(Collection<UserRole> roles);

    List<User> findByRoleAndApprovalStatus(UserRole role, ApprovalStatus approvalStatus);

    List<User> findByRole(UserRole role);

    boolean existsByCustomRoleId(String customRoleId);

    @Query("SELECT u FROM User u WHERE u.id IN :ids")
    List<User> findAllByIds(@Param("ids") Collection<UUID> ids);

    /** Case-insensitive, as findByEmailIgnoringCase. */
    @Query("SELECT u FROM User u WHERE lower(u.email) IN :emails")
    List<User> findAllByEmailsIgnoringCase(@Param("emails") Collection<String> emails);

    /**
     * Account verification: unverified users of these roles, released (required true) or still
     * waiting (false). Pass a non-empty roles list.
     */
    long countByRoleInAndEmailVerifiedAtIsNullAndVerificationRequired(Collection<UserRole> roles, boolean required);

    /** Account verification: the oldest waiting users first (created_at, then id). */
    @Query("SELECT u.id FROM User u WHERE u.role IN :roles AND u.emailVerifiedAt IS NULL"
            + " AND u.verificationRequired = false ORDER BY u.createdAt, u.id")
    List<UUID> findVerificationWaitingIds(@Param("roles") Collection<UserRole> roles, Pageable page);

    /** Account verification: ask these users to verify at their next login. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("UPDATE User u SET u.verificationRequired = true, u.verificationReleasedAt = :at,"
            + " u.verificationReleasedBy = :by WHERE u.id IN :ids")
    int releaseVerification(@Param("ids") Collection<UUID> ids, @Param("at") java.time.Instant at,
            @Param("by") String by);
}
