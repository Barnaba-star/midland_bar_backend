package com.midland.bar.DataCare;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

/**
 * How the system keeps its database small (owner, 2026-12-07: "options zote"):
 * how long sales stay live before they are archived, whether that happens by
 * itself, how long an unpaid branch keeps its history live, and the price of
 * a GB used to estimate the bill. One row.
 */
@Entity
@Table(name = "data_care_settings")
@Getter
@Setter
public class DataCareSetting {

    @Id
    @Column(name = "id")
    private Integer id = 1;

    /** Months of sales kept live; older goes to the archive (daily totals stay). */
    @Column(name = "live_months")
    private Integer liveMonths = 12;

    /** Archive by itself on the 1st of each month - off until ROOT turns it on. */
    @Column(name = "auto_archive")
    private Boolean autoArchive = false;

    /** A branch unpaid this many months: its history goes to the archive (back when it pays). 0 = never. */
    @Column(name = "unpaid_archive_months")
    private Integer unpaidArchiveMonths = 3;

    /** Database GB price, USD a month - for the estimate only. */
    @Column(name = "usd_per_gb")
    private Double usdPerGb = 0.25;
}
