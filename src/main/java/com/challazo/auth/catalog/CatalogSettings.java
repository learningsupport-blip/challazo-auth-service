package com.challazo.auth.catalog;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import com.challazo.auth.common.AppException;

/**
 * CATALOG_MANAGED_EXTERNALLY=true: products, universities and batches are managed in Challazo
 * and arrive through /internal/catalog. The admin create, update and delete endpoints are then
 * refused. Reads keep working.
 */
@Component
public class CatalogSettings {

    private final boolean managedExternally;

    public CatalogSettings(@Value("${app.catalog.managed-externally:false}") boolean managedExternally) {
        this.managedExternally = managedExternally;
    }

    public boolean isManagedExternally() {
        return managedExternally;
    }

    /** 409 CATALOG_MANAGED_EXTERNALLY when the catalog is managed in Challazo. */
    public void assertLocallyManaged() {
        if (managedExternally) {
            throw new AppException(HttpStatus.CONFLICT, "CATALOG_MANAGED_EXTERNALLY",
                    "Products, universities and batches are managed in Challazo. Make this change there.");
        }
    }
}
