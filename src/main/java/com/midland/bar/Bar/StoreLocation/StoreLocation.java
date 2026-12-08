package com.midland.bar.Bar.StoreLocation;

import com.midland.bar.Utils.TenantEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * A place in a branch where goods are kept (owner, 2026-12-05): Main Store,
 * Stoo ya Bar, Freezer... Registered in Setting > Zaidi > Store. Every branch
 * has "Main Store" by default; it cannot be taken away. Stock does not point
 * here yet - that is the next step. Who keeps it is set on the user
 * (Setting > Watumiaji), not here (owner, 2026-12-05).
 */
@Entity
@Getter
@Setter
@NoArgsConstructor
@Table(name = "store_locations", indexes = @Index(name = "idx_store_locations_branch", columnList = "branch_uid"))
public class StoreLocation extends TenantEntity {

    @Column(name = "name", nullable = false, length = 60)
    private String name;

    /** Where it is: "Nyuma ya jiko", "Ghorofa ya kwanza". */
    @Column(name = "place", length = 120)
    private String place;

    @Column(name = "description", length = 255)
    private String description;

    /** The branch's Main Store: made by itself, never deleted. */
    @Column(name = "main_store")
    private Boolean mainStore = false;

    /**
     * Its kundi (owner, 2026-12-08): COUNTER, SHISHER, POOL, CHEF, JUICE, BISS -
     * the station whose orders it takes. Two of one kundi (Counter 1, Counter 2)
     * and the waiter is asked which one an item goes to. Null = COUNTER.
     */
    @Column(name = "station", length = 20)
    private String station;

    @Column(name = "sort_order")
    private Integer sortOrder;
}
