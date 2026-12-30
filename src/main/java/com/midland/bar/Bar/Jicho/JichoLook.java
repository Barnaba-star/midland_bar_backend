package com.midland.bar.Bar.Jicho;

import com.midland.bar.Utils.SupperEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDate;

/**
 * "Huyu ni ..." (owner, 2026-12-29): a boss touched a person on the camera picture and said which
 * staff it is. The cut-out teaches Jicho that staff's clothes for ONE day; it is deleted afterwards.
 */
@Entity
@Getter
@Setter
@Table(name = "bar_jicho_looks", indexes = @Index(name = "idx_bar_jicho_look_day", columnList = "branch_uid, look_day"))
public class JichoLook extends SupperEntity {
    @Column(name = "branch_uid", nullable = false) private String branchUid;
    @Column(name = "staff_uid", nullable = false) private String staffUid;
    @Column(name = "look_day", nullable = false) private LocalDate day;
    @Column(name = "file_name", nullable = false, length = 120) private String fileName;
    /** Where it was seen: clothes are compared only on this camera, around this box (x1,y1,x2,y2 as 0..1). */
    @Column(name = "camera_uid") private String cameraUid;
    @Column(name = "box", length = 80) private String box;
    /** Which person on which picture: saying it again for the same person replaces the first answer. */
    @Column(name = "source_key", length = 200) private String sourceKey;
    @Column(name = "said_by", length = 120) private String saidBy;
}
