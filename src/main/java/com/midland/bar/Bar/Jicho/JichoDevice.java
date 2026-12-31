package com.midland.bar.Bar.Jicho;

import com.midland.bar.Utils.SupperEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * A branch computer running Jicho. Paired with a code, it then signs every call with its key -
 * the key belongs to this branch only, so everything it sends lands in this branch.
 */
@Entity
@Getter
@Setter
@Table(name = "bar_jicho_devices", indexes = {
        @Index(name = "idx_bar_jicho_device_branch", columnList = "branch_uid"),
        @Index(name = "idx_bar_jicho_device_key", columnList = "device_key", unique = true)
})
public class JichoDevice extends SupperEntity {
    @Column(name = "branch_uid", nullable = false) private String branchUid;
    @Column(name = "name", length = 120) private String name;
    @Column(name = "os", length = 160) private String os;
    @Column(name = "device_key", nullable = false, length = 48) private String deviceKey;
    @Column(name = "active") private Boolean active = true;
    @Column(name = "version", length = 20) private String version;
    @Column(name = "created_at") private LocalDateTime createdAt = LocalDateTime.now();
    @Column(name = "last_seen_at") private LocalDateTime lastSeenAt;
    /** The cameras as Jicho last reported them (json). */
    @Column(name = "status_json", columnDefinition = "text") private String statusJson;
    /** The full menu of huduma this Jicho can do, as it sent on pairing (json). The page shows these as ticks. */
    @Column(name = "huduma_json", columnDefinition = "text") private String hudumaJson;
    /** "Jicho imezimika" already told for this silence. */
    @Column(name = "offline_told") private Boolean offlineTold = false;
}
