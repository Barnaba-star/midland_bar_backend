package com.midland.bar.Bar.Jicho;

import com.midland.bar.Utils.SupperEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * A short video with sound (owner, 2026-12-30): 10 seconds before and 10 after a boss asked, or
 * of a case. Only the CEO, managers and root open it; it is deleted after 7 days.
 */
@Entity
@Getter
@Setter
@Table(name = "bar_jicho_clips", indexes = {
        @Index(name = "idx_bar_jicho_clip_branch_time", columnList = "branch_uid, created_at"),
        @Index(name = "idx_bar_jicho_clip_source", columnList = "branch_uid, source_key", unique = true)
})
public class JichoClip extends SupperEntity {
    @Column(name = "branch_uid", nullable = false) private String branchUid;
    @Column(name = "camera_uid", nullable = false) private String cameraUid;
    @Column(name = "camera_name", length = 60) private String cameraName;
    /** The case it belongs to; null = a boss asked for it. */
    @Column(name = "event_uid") private String eventUid;
    /** The request or event it answers: the same one is kept once. */
    @Column(name = "source_key", nullable = false, length = 80) private String sourceKey;
    @Column(name = "file_name", nullable = false, length = 120) private String fileName;
    @Column(name = "taken_at") private LocalDateTime takenAt;
    @Column(name = "seconds") private Integer seconds;
    @Column(name = "with_sound") private Boolean sound = false;
    @Column(name = "asked_by", length = 120) private String askedBy;
    @Column(name = "created_at") private LocalDateTime createdAt = LocalDateTime.now();
}
