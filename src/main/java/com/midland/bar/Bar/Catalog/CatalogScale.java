package com.midland.bar.Bar.Catalog;

import com.midland.bar.Utils.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Mipangilio > Huduma na Malighafi > Vipimo (owner, 2026-12-03): the scales
 * the main office uses - Kilo, Lita to buy by; Portion, Mshikaki, Pande, Nusu
 * to split into. Mgawanyo picks from them.
 */
@Entity
@Getter
@Setter
@NoArgsConstructor
@Table(name = "catalog_scales")
public class CatalogScale extends BaseEntity {

    @Column(name = "name", nullable = false, length = 60)
    private String name;
}
