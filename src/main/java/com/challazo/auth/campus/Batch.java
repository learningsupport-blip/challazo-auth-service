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
    @JoinColumn(name = "university_id", nullable = false, updatable = false)
    private University university;

    @Column(nullable = false, length = 100)
    private String name;

    /** Strength of this batch: how many students are in it. */
    @Column(name = "total_students", nullable = false)
    private int totalStudents;

    @Column(name = "created_by")
    private UUID createdBy;

    protected Batch() {
    }

    public Batch(University university, String name, int totalStudents, UUID createdBy) {
        this.university = university;
        this.name = name;
        this.totalStudents = totalStudents;
        this.createdBy = createdBy;
    }

    public University getUniversity() {
        return university;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public int getTotalStudents() {
        return totalStudents;
    }

    public void setTotalStudents(int totalStudents) {
        this.totalStudents = totalStudents;
    }

    public UUID getCreatedBy() {
        return createdBy;
    }
}
