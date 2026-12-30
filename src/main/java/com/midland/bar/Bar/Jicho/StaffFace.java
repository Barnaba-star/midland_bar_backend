package com.midland.bar.Bar.Jicho;

import com.midland.bar.Utils.SupperEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * One registered face picture of a team member, so the camera can tell
 * the team from customers (owner, 2026-11-19). The bytes live only in the
 * database (stored_files), never in the public photo folder, and are served
 * to the CEO/manager only. Removing a face deletes the bytes for good.
 */
@Entity
@Getter
@Setter
@Table(name = "bar_staff_faces", indexes = @Index(name = "idx_bar_staff_face_staff", columnList = "branch_uid, staff_uid"))
public class StaffFace extends SupperEntity {
    @Column(name = "branch_uid", nullable = false) private String branchUid;
    @Column(name = "staff_uid", nullable = false) private String staffUid;
    @Column(name = "file_name", nullable = false, length = 120) private String fileName;
    @Column(name = "created_at") private LocalDateTime createdAt = LocalDateTime.now();
    /** Taken by the branch camera (Jicho): which picture and person. Null = a phone picture. */
    @Column(name = "source_key", length = 200) private String sourceKey;
    @Column(name = "created_by", length = 120) private String createdBy;
}
