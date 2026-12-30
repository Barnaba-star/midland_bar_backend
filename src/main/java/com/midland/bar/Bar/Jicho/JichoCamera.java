package com.midland.bar.Bar.Jicho;

import com.midland.bar.Utils.SupperEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * A camera of the branch NVR, as the system wants Jicho to use it: which channel, and which
 * modules (eneo with its zones drawn on the snapshot, watu, ulinzi) - see Jicho/PROTOCOL.md.
 */
@Entity
@Getter
@Setter
@Table(name = "bar_jicho_cameras", indexes = @Index(name = "idx_bar_jicho_camera_branch", columnList = "branch_uid"))
public class JichoCamera extends SupperEntity {
    @Column(name = "branch_uid", nullable = false) private String branchUid;
    @Column(name = "name", length = 60) private String name;
    @Column(name = "channel") private Integer channel = 1;
    @Column(name = "stream") private Integer stream = 1;
    @Column(name = "modules_json", columnDefinition = "text") private String modulesJson;
    @Column(name = "active") private Boolean active = true;
    @Column(name = "want_snapshot") private Boolean wantSnapshot = true;
    @Column(name = "snapshot_file", length = 120) private String snapshotFile;
    @Column(name = "snapshot_at") private LocalDateTime snapshotAt;
    /** People Jicho found on that picture: [{box:[x1,y1,x2,y2] 0..1, staffUid, how}]. */
    @Column(name = "people_json", columnDefinition = "text") private String peopleJson;
    /** A boss pressed "Chukua video" at this moment (null = nothing asked). */
    @Column(name = "video_asked_at") private LocalDateTime videoAskedAt;
    @Column(name = "video_asked_by", length = 120) private String videoAskedBy;
    @Column(name = "created_at") private LocalDateTime createdAt = LocalDateTime.now();
}
