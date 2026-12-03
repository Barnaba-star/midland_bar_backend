package com.midland.bar.Bar.Catalog;

import com.midland.bar.Utils.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Mipangilio > Huduma na Malighafi > Huduma (owner, 2026-12-03): the main
 * office's groups of services - Vinywaji, Chakula, Shisha, Pool Table and any
 * it adds. Each stands on one of the system's kinds (DRINK, JUICE, FOOD,
 * SHISHA, POOL) so reports and commission keep working.
 */
@Entity
@Getter
@Setter
@NoArgsConstructor
@Table(name = "catalog_groups")
public class CatalogGroup extends BaseEntity {

    @Column(name = "name", nullable = false, length = 80)
    private String name;

    /** DRINK, JUICE, FOOD, SHISHA or POOL. */
    @Column(name = "base_category", nullable = false, length = 20)
    private String baseCategory;

    @Column(name = "sort_order")
    private Integer sortOrder;
}
