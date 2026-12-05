package com.midland.bar.Bar.StoreLocation;

import com.midland.bar.Utils.TenantEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * Makabidhiano ya store (owner, 2026-12-05): a store keeper counts their
 * store by eye against what the system says and sends it; the manager reads
 * it in Ripoti > Makabidhiano ya Store. It records only - stock is not changed.
 */
@Entity
@Getter
@Setter
@NoArgsConstructor
@Table(name = "store_handovers", indexes = @Index(name = "idx_store_handovers_branch_sent", columnList = "branch_uid, sent_at"))
public class StoreHandover extends TenantEntity {

    @Column(name = "user_uid", length = 64)
    private String userUid;

    @Column(name = "user_name", length = 120)
    private String userName;

    /** The keeper's stores at the time, "Stoo ya Counter, Freezer". */
    @Column(name = "store_names", length = 255)
    private String storeNames;

    @Column(name = "sent_at")
    private LocalDateTime sentAt;

    /** [{serviceUid, name, expected, counted, diff, unitsPerPack, packUnit, unitCost}] */
    @Column(name = "lines", columnDefinition = "TEXT")
    private String lines;

    @Column(name = "items_counted")
    private Integer itemsCounted;

    /** Units missing (expected - counted, summed where counted is less). */
    @Column(name = "short_units")
    private Integer shortUnits;

    @Column(name = "short_value")
    private Long shortValue;

    /** Units found over what the system expected. */
    @Column(name = "over_units")
    private Integer overUnits;

    @Column(name = "note", length = 500)
    private String note;

    /** SENT, then CONFIRMED by the manager - the system's stock set to what was counted. */
    @Column(name = "status", length = 20)
    private String status = "SENT";

    @Column(name = "confirmed_by", length = 120)
    private String confirmedBy;

    @Column(name = "confirmed_at")
    private LocalDateTime confirmedAt;

    @Column(name = "manager_note", length = 500)
    private String managerNote;
}
