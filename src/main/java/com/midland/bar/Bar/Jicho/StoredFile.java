package com.midland.bar.Bar.Jicho;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * Jicho's pictures and videos. Kept in the database and not in the uploads folder: every
 * signed-in user (waiters too) may read /uploads/**, and these are faces and people talking.
 */
@Entity(name = "JichoStoredFile")
@Getter
@Setter
@Table(name = "bar_jicho_files")
public class StoredFile {
    @Id
    @Column(name = "name", length = 160) private String name;
    @Column(name = "content_type", length = 60) private String contentType;
    @Column(name = "data", nullable = false, columnDefinition = "bytea") private byte[] data;
    @Column(name = "created_at") private LocalDateTime createdAt = LocalDateTime.now();
}
