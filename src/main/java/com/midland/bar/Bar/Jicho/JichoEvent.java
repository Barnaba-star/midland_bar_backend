package com.midland.bar.Bar.Jicho;

import com.midland.bar.Utils.SupperEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * Something Jicho saw. A person seen while the bar is closed is a "case" (suspicious): its picture
 * is kept and the boss marks it Kweli / Si kweli. Tables without a bill come later, on the same rows.
 */
@Entity
@Getter
@Setter
@Table(name = "bar_jicho_events", indexes = {
        @Index(name = "idx_bar_jicho_event_branch_time", columnList = "branch_uid, created_at"),
        @Index(name = "idx_bar_jicho_event_eid", columnList = "event_id", unique = true)
})
public class JichoEvent extends SupperEntity {
    @Column(name = "branch_uid", nullable = false) private String branchUid;
    @Column(name = "device_uid") private String deviceUid;
    @Column(name = "event_id", nullable = false, length = 64) private String eventId;
    @Column(name = "module", length = 20) private String module;
    @Column(name = "type", length = 40) private String type;
    @Column(name = "camera_uid") private String cameraUid;
    @Column(name = "camera_name", length = 60) private String cameraName;
    @Column(name = "zone_id", length = 40) private String zoneId;
    @Column(name = "zone_name", length = 60) private String zoneName;
    @Column(name = "staff_uid") private String staffUid;
    @Column(name = "staff_name", length = 120) private String staffName;
    @Column(name = "started_at") private LocalDateTime startedAt;
    @Column(name = "ended_at") private LocalDateTime endedAt;
    @Column(name = "minutes") private Double minutes;
    @Column(name = "payload", columnDefinition = "text") private String payload;
    @Column(name = "image_file", length = 120) private String imageFile;
    @Column(name = "suspicious") private Boolean suspicious = false;
    /** KWELI | SI_KWELI, set by the boss. */
    @Column(name = "verdict", length = 12) private String verdict;
    @Column(name = "verdict_by", length = 120) private String verdictBy;
    @Column(name = "created_at") private LocalDateTime createdAt = LocalDateTime.now();
}
