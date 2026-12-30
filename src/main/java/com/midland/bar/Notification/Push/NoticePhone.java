package com.midland.bar.Notification.Push;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

/** A phone that shows one user's notices even when it is locked or the app is closed (owner, 2026-12-30). */
@Entity
@Getter
@Setter
@NoArgsConstructor
@Table(name = "notice_phones", indexes = @Index(name = "idx_notice_phone_user", columnList = "user_uid"))
public class NoticePhone {
    /** The phone's Firebase token: one phone belongs to whoever signed in last. */
    @Id
    @Column(name = "token", length = 512)
    private String token;
    @Column(name = "user_uid", nullable = false)
    private String userUid;
    /** 'sw' or 'en': the language the app is in. */
    @Column(name = "lang", length = 2)
    private String lang;
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;
}
