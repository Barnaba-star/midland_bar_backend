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
 * here yet - that is the next step.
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

    /** Who looks after it. */
    @Column(name = "keeper", length = 80)
    private String keeper;

    @Column(name = "description", length = 255)
    private String description;

    /** The branch's Main Store: made by itself, never deleted. */
    @Column(name = "main_store")
    private Boolean mainStore = false;

    @Column(name = "sort_order")
    private Integer sortOrder;
}
