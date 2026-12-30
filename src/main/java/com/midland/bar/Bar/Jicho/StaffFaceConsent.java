package com.midland.bar.Bar.Jicho;

import com.midland.bar.Utils.SupperEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * A team member's yes to having their face registered (a face is sensitive
 * personal data - PDPA 2022). No yes, no face pictures; withdrawing deletes
 * every picture of them.
 */
@Entity
@Getter
@Setter
@Table(name = "bar_staff_face_consents", indexes = @Index(name = "idx_bar_face_consent_staff", columnList = "branch_uid, staff_uid", unique = true))
public class StaffFaceConsent extends SupperEntity {
    @Column(name = "branch_uid", nullable = false) private String branchUid;
    @Column(name = "staff_uid", nullable = false) private String staffUid;
    @Column(name = "agreed") private Boolean agreed = false;
    @Column(name = "agreed_at") private LocalDateTime agreedAt;
    @Column(name = "agreed_by", length = 120) private String agreedBy;
    @Column(name = "withdrawn_at") private LocalDateTime withdrawnAt;
}
