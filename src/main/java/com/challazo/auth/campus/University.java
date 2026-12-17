package com.challazo.auth.campus;

import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import com.challazo.auth.common.BaseEntity;

/** A NIAT campus. Students pick one when completing their profile. */
@Entity
@Table(name = "universities")
public class University extends BaseEntity {

    @Column(nullable = false, length = 200)
    private String name;

    @Column(nullable = false, length = 200)
    private String location;

    @Convert(converter = CollegeType.DbConverter.class)
    @Column(name = "college_type", nullable = false, length = 20)
    private CollegeType collegeType = CollegeType.NIAT;

    /** Optional campus headcount, only for NIAT. Batches carry their own strength. */
    @Column(name = "total_students")
    private Integer totalStudents;

    @Column(name = "created_by")
    private UUID createdBy;

    /** False when Challazo removed it but students still use it. Hidden from the sign-up lists. */
    @Column(name = "is_active", nullable = false)
    private boolean active = true;

    protected University() {
    }

    public University(String name, String location, CollegeType collegeType, Integer totalStudents, UUID createdBy) {
        this.name = name;
        this.location = location;
        this.collegeType = collegeType;
        this.totalStudents = totalStudents;
        this.createdBy = createdBy;
    }

    /** "{name}, {location}", the option text in the registration dropdown. */
    public String getDisplayLabel() {
        return name + ", " + location;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getLocation() {
        return location;
    }

    public void setLocation(String location) {
        this.location = location;
    }

    public CollegeType getCollegeType() {
        return collegeType;
    }

    public void setCollegeType(CollegeType collegeType) {
        this.collegeType = collegeType;
    }

    public Integer getTotalStudents() {
        return totalStudents;
    }

    public void setTotalStudents(Integer totalStudents) {
        this.totalStudents = totalStudents;
    }

    public UUID getCreatedBy() {
        return createdBy;
    }

    public boolean isActive() {
        return active;
    }

    public void setActive(boolean active) {
        this.active = active;
    }
}
