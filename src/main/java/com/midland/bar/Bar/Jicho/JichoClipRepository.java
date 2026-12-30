package com.midland.bar.Bar.Jicho;

import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDateTime;
import java.util.List;

public interface JichoClipRepository extends JpaRepository<JichoClip, String> {
    List<JichoClip> findTop200ByBranchUidAndCreatedAtAfterOrderByCreatedAtDesc(String branchUid, LocalDateTime after);

    long countByBranchUidAndCreatedAtAfter(String branchUid, LocalDateTime after);

    boolean existsByBranchUidAndSourceKey(String branchUid, String sourceKey);

    List<JichoClip> findByCreatedAtBefore(LocalDateTime before);
}
