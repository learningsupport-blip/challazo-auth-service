package com.challazo.auth.campus.dto;

import java.util.Objects;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import com.challazo.auth.campus.CollegeType;

/**
 * Partial update. Omitted (or null) name, location and college_type keep their stored value.
 *
 * total_students: omitted keeps the current value, an explicit {@code null} clears it. It is
 * always cleared when the university is (or becomes) Non NIAT. A class rather than a record so
 * "omitted" and "null" can be told apart.
 */
public final class UniversityUpdateRequest {

    @Size(max = 200)
    @Pattern(regexp = ".*\\S.*", message = "must not be blank")
    private String name;

    @Size(max = 200)
    @Pattern(regexp = ".*\\S.*", message = "must not be blank")
    private String location;

    private CollegeType collegeType;

    @Min(1)
    @Max(1_000_000)
    private Integer totalStudents;

    private boolean totalStudentsSent;

    public UniversityUpdateRequest() {
    }

    public UniversityUpdateRequest(String name, String location, CollegeType collegeType) {
        this.name = name;
        this.location = location;
        this.collegeType = collegeType;
    }

    /** Same request, with total_students sent (null clears it). */
    public UniversityUpdateRequest withTotalStudents(Integer totalStudents) {
        setTotalStudents(totalStudents);
        return this;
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
        this.totalStudentsSent = true;
    }

    /** True when the body had a total_students field, even if it was null. */
    @JsonIgnore
    public boolean isTotalStudentsSent() {
        return totalStudentsSent;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof UniversityUpdateRequest other
                && Objects.equals(name, other.name)
                && Objects.equals(location, other.location)
                && collegeType == other.collegeType
                && Objects.equals(totalStudents, other.totalStudents)
                && totalStudentsSent == other.totalStudentsSent;
    }

    @Override
    public int hashCode() {
        return Objects.hash(name, location, collegeType, totalStudents, totalStudentsSent);
    }

    @Override
    public String toString() {
        return "UniversityUpdateRequest[name=" + name + ", location=" + location + ", collegeType=" + collegeType
                + ", totalStudents=" + (totalStudentsSent ? totalStudents : "<omitted>") + "]";
    }
}
