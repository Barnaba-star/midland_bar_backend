package com.midland.bar.Bar.Area;

import com.midland.bar.Utils.TenantEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** What one service sells for in one area. No row: the service's own (Kawaida) price. */
@Entity
@Getter
@Setter
@NoArgsConstructor
@Table(name = "service_area_prices", indexes = {
        @Index(name = "idx_service_area_prices_branch", columnList = "branch_uid"),
        @Index(name = "idx_service_area_prices_pair", columnList = "service_uid, area_uid")
})
public class ServiceAreaPrice extends TenantEntity {

    @Column(name = "service_uid", nullable = false)
    private String serviceUid;

    @Column(name = "area_uid", nullable = false)
    private String areaUid;

    @Column(name = "price", nullable = false)
    private Integer price;
}
