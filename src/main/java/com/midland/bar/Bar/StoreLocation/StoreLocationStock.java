package com.midland.bar.Bar.StoreLocation;

import com.midland.bar.Utils.TenantEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * How much of an item sits in a store other than Main Store (owner,
 * 2026-12-05): Castle Lite 20 crates -> Store A 5, Store B 3, the rest stays
 * in Main Store. Quantity in the item's own units (bottles), like
 * stockQuantity. Main Store has no row: it is the total minus these.
 */
@Entity
@Getter
@Setter
@NoArgsConstructor
@Table(name = "store_location_stock", indexes = {
        @Index(name = "idx_sls_branch_service", columnList = "branch_uid, service_uid"),
        @Index(name = "idx_sls_store", columnList = "store_location_uid")
})
public class StoreLocationStock extends TenantEntity {

    @Column(name = "store_location_uid", nullable = false, length = 64)
    private String storeLocationUid;

    @Column(name = "service_uid", nullable = false, length = 64)
    private String serviceUid;

    @Column(name = "quantity", nullable = false)
    private Integer quantity = 0;
}
