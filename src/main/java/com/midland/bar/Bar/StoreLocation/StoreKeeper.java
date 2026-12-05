package com.midland.bar.Bar.StoreLocation;

import com.midland.bar.Utils.TenantEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * A user given a store to look after (owner, 2026-12-05): set from Setting >
 * Watumiaji > "Kabidhi store", not on the store itself. A user may hold
 * several stores; a store may have several keepers.
 */
@Entity
@Getter
@Setter
@NoArgsConstructor
@Table(name = "store_keepers", indexes = {
        @Index(name = "idx_store_keepers_branch", columnList = "branch_uid"),
        @Index(name = "idx_store_keepers_user", columnList = "user_uid")
})
public class StoreKeeper extends TenantEntity {

    @Column(name = "user_uid", nullable = false, length = 64)
    private String userUid;

    @Column(name = "store_location_uid", nullable = false, length = 64)
    private String storeLocationUid;
}
