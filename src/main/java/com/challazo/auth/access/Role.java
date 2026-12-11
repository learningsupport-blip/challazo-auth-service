package com.challazo.auth.access;

import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

/**
 * A staff role. The id is the role's key (slug of its name), as in challazo-backend:
 * the built-in "admin" role or a custom one.
 */
@Entity
@Table(name = "roles")
public class Role {

    public static final String ADMIN_ID = "admin";

    @Id
    @Column(length = 80)
    private String id;

    @Column(nullable = false, length = 80)
    private String name;

    @Column(name = "key", nullable = false, length = 80)
    private String key;

    @Column(name = "built_in", nullable = false)
    private boolean builtIn;

    @Column(nullable = false)
    private boolean assignable = true;

    @Column(length = 200)
    private String summary;

    @Column(name = "created_by")
    private UUID createdBy;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "role_permissions", joinColumns = @JoinColumn(name = "role_id"))
    @Column(name = "permission_key", length = 50)
    @OrderBy
    private Set<String> permissions = new LinkedHashSet<>();

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Role() {
    }

    public Role(String key, String name, Set<String> permissions, UUID createdBy) {
        this.id = key;
        this.key = key;
        this.name = name;
        this.permissions = new LinkedHashSet<>(permissions);
        this.createdBy = createdBy;
    }

    public String getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getKey() {
        return key;
    }

    public boolean isBuiltIn() {
        return builtIn;
    }

    public boolean isAssignable() {
        return assignable;
    }

    public String getSummary() {
        return summary;
    }

    public UUID getCreatedBy() {
        return createdBy;
    }

    public Set<String> getPermissions() {
        return permissions;
    }

    public void setPermissions(Set<String> permissions) {
        this.permissions.clear();
        this.permissions.addAll(permissions);
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
