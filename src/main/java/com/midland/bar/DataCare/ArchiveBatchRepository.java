package com.midland.bar.DataCare;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;

public interface ArchiveBatchRepository extends JpaRepository<ArchiveBatch, String> {
    @Query("SELECT b FROM ArchiveBatch b ORDER BY b.createdAt DESC")
    List<ArchiveBatch> findAllNewestFirst();

    @Query("SELECT b FROM ArchiveBatch b WHERE b.branchUid = :branch AND b.reason = 'UNPAID' AND b.restoredAt IS NULL ORDER BY b.createdAt DESC")
    List<ArchiveBatch> findUnpaidOpen(String branch);

    @Query("SELECT DISTINCT b.branchUid FROM ArchiveBatch b WHERE b.reason = 'UNPAID' AND b.restoredAt IS NULL")
    List<String> branchesArchivedUnpaid();
}
