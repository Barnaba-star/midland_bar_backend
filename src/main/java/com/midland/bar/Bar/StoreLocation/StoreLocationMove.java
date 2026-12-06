package com.midland.bar.Bar.StoreLocation;

import com.midland.bar.Utils.TenantEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * One movement in a store other than Main Store (owner, 2026-12-07), for the
 * report "the counter was given 24, sold 18, 6 are left": GIVEN (Gawa put more
 * in), BACK (Gawa took some out, or the store was removed), SOLD (a keeper's
 * sale out of it), COUNT (a confirmed handover's correction). Quantity in the
 * item's units, positive into the store, negative out of it.
 */
@Entity
@Getter
@Setter
@NoArgsConstructor
@Table(name = "store_location_moves", indexes = {
        @Index(name = "idx_slm_branch_at", columnList = "branch_uid, moved_at"),
        @Index(name = "idx_slm_store", columnList = "store_location_uid")
})
public class StoreLocationMove extends TenantEntity {

    public static final String GIVEN = "GIVEN", BACK = "BACK", SOLD = "SOLD", COUNT = "COUNT";

    @Column(name = "store_location_uid", nullable = false, length = 64)
    private String storeLocationUid;

    @Column(name = "service_uid", nullable = false, length = 64)
    private String serviceUid;

    @Column(name = "kind", nullable = false, length = 10)
    private String kind;

    @Column(name = "quantity", nullable = false)
    private Integer quantity = 0;

    @Column(name = "moved_at", nullable = false)
    private LocalDateTime movedAt = LocalDateTime.now();

    @Column(name = "moved_by", length = 120)
    private String movedBy;
}
