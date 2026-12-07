package com.midland.bar.DataCare;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDate;

/**
 * What stays live of an archived day (owner, 2026-12-07): its totals - per
 * day (bills, money), per item (quantity, sales, cost) and per staff member
 * (sales, commission) - so old periods still report, in a few rows.
 */
@Entity
@Table(name = "archive_day_totals", indexes = {
        @Index(name = "idx_archive_totals_branch_day", columnList = "branch_uid, day, kind"),
        @Index(name = "idx_archive_totals_batch", columnList = "batch_uid")})
@Getter
@Setter
public class ArchiveDayTotal {
    @Id
    @Column(name = "uid", length = 40) private String uid;
    @Column(name = "batch_uid", length = 40) private String batchUid;
    @Column(name = "branch_uid", length = 60) private String branchUid;
    @Column(name = "day") private LocalDate day;
    /** DAY, ITEM or STAFF. */
    @Column(name = "kind", length = 6) private String kind;
    @Column(name = "ref_uid", length = 60) private String refUid;
    @Column(name = "name", length = 200) private String name;
    @Column(name = "quantity") private Long quantity;
    @Column(name = "amount") private Long amount;
    @Column(name = "cost") private Long cost;
    @Column(name = "staff_amount") private Long staffAmount;
    @Column(name = "bills") private Long bills;
}
