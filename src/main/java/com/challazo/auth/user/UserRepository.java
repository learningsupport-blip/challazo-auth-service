package com.challazo.auth.user;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface UserRepository extends JpaRepository<User, UUID> {

    /** Emails are stored lower-case; pass a lower-case email. */
    Optional<User> findByEmail(String email);

    boolean existsByEmail(String email);

    Optional<User> findByMobileNo(String mobileNo);

    Optional<User> findByNiatId(String niatId);

    Optional<User> findByEmployeeId(String employeeId);

    long countByProductId(UUID productId);

    long countByUniversityId(UUID universityId);

    long countByBatchId(UUID batchId);

    boolean existsByRole(UserRole role);

    List<User> findByRoleIn(Collection<UserRole> roles);

    List<User> findByRoleAndApprovalStatus(UserRole role, ApprovalStatus approvalStatus);

    List<User> findByRole(UserRole role);

    boolean existsByCustomRoleId(String customRoleId);

    @Query("SELECT u FROM User u WHERE u.id IN :ids")
    List<User> findAllByIds(@Param("ids") Collection<UUID> ids);
}
