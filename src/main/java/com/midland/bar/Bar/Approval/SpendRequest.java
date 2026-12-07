package com.midland.bar.Bar.Approval;

import com.midland.bar.Utils.TenantEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * A payout waiting for the CEO (owner, 2026-12-07): Tumia from a pot of
 * Mapato & Matumizi (SPEND) or Lipa Manunuzi (PURCHASE). Nothing leaves the
 * pot until it is APPROVED; REJECTED ones never do.
 */
@Entity
@Getter
@Setter
@NoArgsConstructor
@Table(name = "spend_requests", indexes = {
        @Index(name = "idx_spend_requests_branch_status", columnList = "branch_uid, status")
})
public class SpendRequest extends TenantEntity {

    public static final String SPEND = "SPEND", PURCHASE = "PURCHASE";
    public static final String PENDING = "PENDING", APPROVED = "APPROVED", REJECTED = "REJECTED";

    @Column(name = "kind", nullable = false, length = 10)
    private String kind;

    /** The pot (SPEND) or the purchase row (PURCHASE). */
    @Column(name = "target_uid", nullable = false, length = 64)
    private String targetUid;

    @Column(name = "week_date")
    private LocalDate weekDate;

    /** What it is paid from, e.g. "Usafi" or "Castle Lite", for the list. */
    @Column(name = "target_name", length = 160)
    private String targetName;

    @Column(name = "amount", nullable = false)
    private Integer amount;

    @Column(name = "method", length = 20)
    private String method;

    @Column(name = "description", length = 500)
    private String description;

    @Column(name = "status", nullable = false, length = 10)
    private String status = PENDING;

    @Column(name = "requested_by_email", length = 120)
    private String requestedByEmail;

    @Column(name = "requested_by_name", length = 120)
    private String requestedByName;

    @Column(name = "requested_at", nullable = false)
    private LocalDateTime requestedAt = LocalDateTime.now();

    @Column(name = "decided_by_name", length = 120)
    private String decidedByName;

    @Column(name = "decided_at")
    private LocalDateTime decidedAt;

    @Column(name = "decision_note", length = 300)
    private String decisionNote;
}
