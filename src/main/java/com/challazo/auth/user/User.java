package com.challazo.auth.user;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import com.challazo.auth.campus.Batch;
import com.challazo.auth.campus.CollegeType;
import com.challazo.auth.campus.University;
import com.challazo.auth.common.BaseEntity;
import com.challazo.auth.product.Product;

/** A login: student, evaluator or staff (Super Admin, Admin, custom role). */
@Entity
@Table(name = "users")
public class User extends BaseEntity {

    @Column(nullable = false, length = 320)
    private String email;

    /** BCrypt. Empty for a migrated user who hasn't logged in yet, or has no password. */
    @Column(name = "password_hash", length = 100)
    private String passwordHash;

    /** Firebase's modified scrypt hash (base64), until the user's first login here. */
    @Column(name = "firebase_password_hash", length = 255)
    private String firebasePasswordHash;

    @Column(name = "firebase_salt", length = 255)
    private String firebaseSalt;

    /** The Firebase user ID of a migrated user; challazo-backend's Firestore document ID. */
    @Column(name = "legacy_uid", length = 128)
    private String legacyUid;

    @Column(name = "imported_from_firebase", nullable = false)
    private boolean importedFromFirebase;

    @Column(name = "first_name", nullable = false, length = 50)
    private String firstName;

    @Column(name = "last_name", nullable = false, length = 50)
    private String lastName = "";

    @Convert(converter = UserRole.DbConverter.class)
    @Column(nullable = false, length = 20)
    private UserRole role;

    @Column(name = "custom_role_id", length = 80)
    private String customRoleId;

    @Convert(converter = ApprovalStatus.DbConverter.class)
    @Column(name = "approval_status", length = 20)
    private ApprovalStatus approvalStatus;

    @Column(name = "is_active", nullable = false)
    private boolean active = true;

    @Column(name = "email_verified_at")
    private Instant emailVerifiedAt;

    @Column(name = "phone_verified", nullable = false)
    private boolean phoneVerified;

    @Column(name = "last_login_at")
    private Instant lastLoginAt;

    /** The Super Admin released this account: login asks it to verify its email (see AccountVerification). */
    @Column(name = "verification_required", nullable = false)
    private boolean verificationRequired;

    @Column(name = "verification_released_at")
    private Instant verificationReleasedAt;

    /** Who released it, as challazo-backend sends it (the Super Admin's email). */
    @Column(name = "verification_released_by", length = 320)
    private String verificationReleasedBy;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_id")
    private Product product;

    @Column(name = "is_nxtwave_student")
    private Boolean nxtwaveStudent;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "university_id")
    private University university;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "batch_id")
    private Batch batch;

    @Column(name = "university_name", length = 200)
    private String universityName;

    @Column(name = "university_location", length = 200)
    private String universityLocation;

    @Column(name = "batch_name", length = 100)
    private String batchName;

    @Convert(converter = CollegeType.DbConverter.class)
    @Column(name = "college_type", length = 20)
    private CollegeType collegeType;

    @Column(name = "niat_id", length = 100)
    private String niatId;

    @Column(name = "college_id", length = 50)
    private String collegeId;

    @Column(name = "mobile_no", length = 20)
    private String mobileNo;

    @Column(name = "employee_id", length = 50)
    private String employeeId;

    @Column(name = "profile_completed", nullable = false)
    private boolean profileCompleted = true;

    @Column(name = "created_by")
    private UUID createdBy;

    protected User() {
    }

    public User(String email, String passwordHash, String firstName, String lastName, UserRole role) {
        this.email = email;
        this.passwordHash = passwordHash;
        this.firstName = firstName;
        this.lastName = lastName == null ? "" : lastName;
        this.role = role;
    }

    /** "First Last", as challazo-backend's name field. */
    public String getName() {
        return (firstName + " " + (lastName == null ? "" : lastName)).strip();
    }

    public boolean isEmailVerified() {
        return emailVerifiedAt != null;
    }

    public String getEmail() {
        return email;
    }

    public void setEmail(String email) {
        this.email = email;
    }

    public String getPasswordHash() {
        return passwordHash;
    }

    public void setPasswordHash(String passwordHash) {
        this.passwordHash = passwordHash;
    }

    public boolean hasFirebasePassword() {
        return firebasePasswordHash != null && firebaseSalt != null;
    }

    public String getFirebasePasswordHash() {
        return firebasePasswordHash;
    }

    public String getFirebaseSalt() {
        return firebaseSalt;
    }

    /** Both or neither (the database checks it). */
    public void setFirebasePassword(String hash, String salt) {
        this.firebasePasswordHash = hash;
        this.firebaseSalt = salt;
    }

    /** The password is now BCrypt; the Firebase hash and salt go. */
    public void replacePassword(String bcryptHash) {
        this.passwordHash = bcryptHash;
        this.firebasePasswordHash = null;
        this.firebaseSalt = null;
    }

    public String getLegacyUid() {
        return legacyUid;
    }

    public void setLegacyUid(String legacyUid) {
        this.legacyUid = legacyUid;
    }

    public boolean isImportedFromFirebase() {
        return importedFromFirebase;
    }

    public void setImportedFromFirebase(boolean importedFromFirebase) {
        this.importedFromFirebase = importedFromFirebase;
    }

    public String getFirstName() {
        return firstName;
    }

    public void setFirstName(String firstName) {
        this.firstName = firstName;
    }

    public String getLastName() {
        return lastName;
    }

    public void setLastName(String lastName) {
        this.lastName = lastName == null ? "" : lastName;
    }

    public UserRole getRole() {
        return role;
    }

    public void setRole(UserRole role) {
        this.role = role;
    }

    public String getCustomRoleId() {
        return customRoleId;
    }

    public void setCustomRoleId(String customRoleId) {
        this.customRoleId = customRoleId;
    }

    public ApprovalStatus getApprovalStatus() {
        return approvalStatus;
    }

    public void setApprovalStatus(ApprovalStatus approvalStatus) {
        this.approvalStatus = approvalStatus;
    }

    public boolean isActive() {
        return active;
    }

    public void setActive(boolean active) {
        this.active = active;
    }

    public Instant getEmailVerifiedAt() {
        return emailVerifiedAt;
    }

    public void setEmailVerifiedAt(Instant emailVerifiedAt) {
        this.emailVerifiedAt = emailVerifiedAt;
    }

    public boolean isPhoneVerified() {
        return phoneVerified;
    }

    public void setPhoneVerified(boolean phoneVerified) {
        this.phoneVerified = phoneVerified;
    }

    public Instant getLastLoginAt() {
        return lastLoginAt;
    }

    public void setLastLoginAt(Instant lastLoginAt) {
        this.lastLoginAt = lastLoginAt;
    }

    public boolean isVerificationRequired() {
        return verificationRequired;
    }

    public void setVerificationRequired(boolean verificationRequired) {
        this.verificationRequired = verificationRequired;
    }

    public Instant getVerificationReleasedAt() {
        return verificationReleasedAt;
    }

    public void setVerificationReleasedAt(Instant verificationReleasedAt) {
        this.verificationReleasedAt = verificationReleasedAt;
    }

    public String getVerificationReleasedBy() {
        return verificationReleasedBy;
    }

    public void setVerificationReleasedBy(String verificationReleasedBy) {
        this.verificationReleasedBy = verificationReleasedBy;
    }

    public Product getProduct() {
        return product;
    }

    public void setProduct(Product product) {
        this.product = product;
    }

    public Boolean getNxtwaveStudent() {
        return nxtwaveStudent;
    }

    public void setNxtwaveStudent(Boolean nxtwaveStudent) {
        this.nxtwaveStudent = nxtwaveStudent;
    }

    public University getUniversity() {
        return university;
    }

    public void setUniversity(University university) {
        this.university = university;
    }

    public Batch getBatch() {
        return batch;
    }

    public void setBatch(Batch batch) {
        this.batch = batch;
    }

    public String getUniversityName() {
        return universityName;
    }

    public void setUniversityName(String universityName) {
        this.universityName = universityName;
    }

    public String getUniversityLocation() {
        return universityLocation;
    }

    public void setUniversityLocation(String universityLocation) {
        this.universityLocation = universityLocation;
    }

    public String getBatchName() {
        return batchName;
    }

    public void setBatchName(String batchName) {
        this.batchName = batchName;
    }

    public CollegeType getCollegeType() {
        return collegeType;
    }

    public void setCollegeType(CollegeType collegeType) {
        this.collegeType = collegeType;
    }

    public String getNiatId() {
        return niatId;
    }

    public void setNiatId(String niatId) {
        this.niatId = niatId;
    }

    public String getCollegeId() {
        return collegeId;
    }

    public void setCollegeId(String collegeId) {
        this.collegeId = collegeId;
    }

    public String getMobileNo() {
        return mobileNo;
    }

    public void setMobileNo(String mobileNo) {
        this.mobileNo = mobileNo;
    }

    public String getEmployeeId() {
        return employeeId;
    }

    public void setEmployeeId(String employeeId) {
        this.employeeId = employeeId;
    }

    public boolean isProfileCompleted() {
        return profileCompleted;
    }

    public void setProfileCompleted(boolean profileCompleted) {
        this.profileCompleted = profileCompleted;
    }

    public UUID getCreatedBy() {
        return createdBy;
    }

    public void setCreatedBy(UUID createdBy) {
        this.createdBy = createdBy;
    }
}
