package com.midland.bar.Bar.Push;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * A waiter's phone that rings (Firebase push) when a customer orders or calls
 * from their bill's QR (owner, 2026-11-15). One row per phone (its Firebase
 * token); signing in as another waiter on the phone moves the row.
 */
@Entity
@Getter
@Setter
@NoArgsConstructor
@Table(name = "bar_push_tokens", indexes = {
        @Index(name = "idx_bar_push_tokens_branch", columnList = "branch_uid, staff_uid")
})
public class PushToken {
    @Id
    @Column(name = "token", length = 400)
    private String token;

    @Column(name = "branch_uid", length = 64, nullable = false)
    private String branchUid;

    @Column(name = "staff_uid", length = 64)
    private String staffUid;

    @Column(name = "user_email", length = 120)
    private String userEmail;

    /** Null: a waiter's phone. APPROVER: the CEO's phone, rung for payouts to approve (owner, 2026-12-07). */
    @Column(name = "purpose", length = 20)
    private String purpose;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;
}
