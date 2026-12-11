package com.challazo.auth.product;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import com.challazo.auth.common.BaseEntity;

@Entity
@Table(name = "products")
public class Product extends BaseEntity {

    @Column(nullable = false, length = 100)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private ProductCategory category;

    @Column(name = "associate_all_niat_campuses", nullable = false)
    private boolean associateAllNiatCampuses;

    @Column(name = "profile_verification_enabled", nullable = false)
    private boolean profileVerificationEnabled;

    @Column(name = "is_active", nullable = false)
    private boolean active = true;

    protected Product() {
    }

    public Product(String name, ProductCategory category, boolean associateAllNiatCampuses,
            boolean profileVerificationEnabled, boolean active) {
        this.name = name;
        this.category = category;
        this.associateAllNiatCampuses = associateAllNiatCampuses;
        this.profileVerificationEnabled = profileVerificationEnabled;
        this.active = active;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public ProductCategory getCategory() {
        return category;
    }

    public void setCategory(ProductCategory category) {
        this.category = category;
    }

    public boolean isAssociateAllNiatCampuses() {
        return associateAllNiatCampuses;
    }

    public void setAssociateAllNiatCampuses(boolean associateAllNiatCampuses) {
        this.associateAllNiatCampuses = associateAllNiatCampuses;
    }

    public boolean isProfileVerificationEnabled() {
        return profileVerificationEnabled;
    }

    public void setProfileVerificationEnabled(boolean profileVerificationEnabled) {
        this.profileVerificationEnabled = profileVerificationEnabled;
    }

    public boolean isActive() {
        return active;
    }

    public void setActive(boolean active) {
        this.active = active;
    }
}
