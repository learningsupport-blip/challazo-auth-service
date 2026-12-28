package com.challazo.auth.access;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import com.challazo.auth.common.AppException;

/**
 * STAFF_MANAGED_EXTERNALLY=true: roles and staff are managed in Challazo and arrive through
 * /internal/roles and /internal/users. This service's own role and staff edits (/admin/access)
 * and evaluator approve / delete (/admin/evaluators) are then refused. Reads keep working.
 */
@Component
public class StaffSettings {

    private final boolean managedExternally;

    public StaffSettings(@Value("${app.staff.managed-externally:false}") boolean managedExternally) {
        this.managedExternally = managedExternally;
    }

    public boolean isManagedExternally() {
        return managedExternally;
    }

    /** 409 STAFF_MANAGED_EXTERNALLY when roles and staff are managed in Challazo. */
    public void assertLocallyManaged() {
        if (managedExternally) {
            throw new AppException(HttpStatus.CONFLICT, "STAFF_MANAGED_EXTERNALLY",
                    "Roles, staff and evaluators are managed in Challazo. Make this change there.");
        }
    }
}
