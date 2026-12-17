package com.challazo.auth.campus;

import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import com.challazo.auth.common.BaseEntity;

/** A batch (for example "2024-2028") of exactly one university. */
@Entity
@Table(name = "batches")
public class Batch extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "university_id", nullable = false)
    private University university;

    @Column(nullable = false, length = 100)
    private String name;

    /** Strength of this batch: how many students are in it. Can be unset on synced batches. */
    @Column(name = "total_students")
    private Integer totalStudents;

    @Column(name = "created_by")
    private UUID createdBy;

    /** False when Challazo removed it but students still use it. Hidden from the sign-up lists. */
    @Column(name = "is_active", nullable = false)
    private boolean active = true;

    protected Batch() {
    }

    public Batch(University university, String name, Integer totalStudents, UUID createdBy) {
        this.university = university;
        this.name = name;
        this.totalStudents = totalStudents;
        this.createdBy = createdBy;
    }

    public University getUniversity() {
        return university;
    }

    /** Only the catalog sync moves a batch, and only while no student uses it. */
    public void setUniversity(University university) {
        this.university = university;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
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
