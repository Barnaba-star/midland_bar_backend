package com.midland.bar.Bar.Area;

import com.midland.bar.Utils.TenantEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * A part of a branch with its own prices (owner, 2026-12-03): VIP, Garden...
 * "Kawaida" is not a row - it is the service's own price, which every branch
 * has. A branch with no areas sells as before and nobody is asked where.
 */
@Entity
@Getter
@Setter
@NoArgsConstructor
@Table(name = "bar_areas", indexes = @Index(name = "idx_bar_areas_branch", columnList = "branch_uid"))
public class BarArea extends TenantEntity {

    @Column(name = "name", nullable = false, length = 40)
    private String name;

    /** The order the buttons show in. */
    @Column(name = "sort_order")
    private Integer sortOrder;
}
