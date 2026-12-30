package com.midland.bar.Bar.Jicho;

import com.midland.bar.Utils.SupperEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

/** A 6-digit code the CEO/manager gives the Jicho computer: 10 minutes, once (owner, 2026-12-24). */
@Entity
@Getter
@Setter
@Table(name = "bar_jicho_pair_codes", indexes = @Index(name = "idx_bar_jicho_code", columnList = "code"))
public class JichoPairCode extends SupperEntity {
    @Column(name = "branch_uid", nullable = false) private String branchUid;
    @Column(name = "code", nullable = false, length = 8) private String code;
    @Column(name = "expires_at", nullable = false) private LocalDateTime expiresAt;
    @Column(name = "used") private Boolean used = false;
    @Column(name = "created_by", length = 120) private String createdBy;
}
