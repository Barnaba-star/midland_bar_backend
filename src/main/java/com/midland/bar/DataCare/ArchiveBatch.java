package com.midland.bar.DataCare;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** One trip of a branch's old records to the archive: what went, where the file is, and whether it came back. */
@Entity
@Table(name = "archive_batches", indexes = @Index(name = "idx_archive_batches_branch", columnList = "branch_uid, created_at"))
@Getter
@Setter
public class ArchiveBatch {
    @Id
    @Column(name = "uid", length = 40)
    private String uid;
    @Column(name = "branch_uid", length = 60) private String branchUid;
    @Column(name = "branch_name", length = 200) private String branchName;
    /** OLD (older than the live months), UNPAID (branch not paying), MANUAL (from the page). */
    @Column(name = "reason", length = 10) private String reason;
    /** Records dated before this day went. */
    @Column(name = "cutoff") private LocalDate cutoff;
    @Column(name = "from_day") private LocalDate fromDay;
    @Column(name = "to_day") private LocalDate toDay;
    @Column(name = "file", length = 300) private String file;
    @Column(name = "file_bytes") private Long fileBytes;
    @Column(name = "row_count") private Long rows;
    @Column(name = "bills") private Long bills;
    @Column(name = "tables_json", length = 4000) private String tablesJson;
    @Column(name = "created_at") private LocalDateTime createdAt;
    @Column(name = "created_by", length = 120) private String createdBy;
    @Column(name = "restored_at") private LocalDateTime restoredAt;
    @Column(name = "restored_by", length = 120) private String restoredBy;
}
