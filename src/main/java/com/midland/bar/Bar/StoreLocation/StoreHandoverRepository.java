package com.midland.bar.Bar.StoreLocation;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;

public interface StoreHandoverRepository extends JpaRepository<StoreHandover, String> {

    @Query("SELECT h FROM StoreHandover h WHERE h.branchUid = :b AND h.isActive = true AND h.sentAt >= :from AND h.sentAt < :to ORDER BY h.sentAt DESC")
    List<StoreHandover> findInBranch(@Param("b") String branchUid, @Param("from") LocalDateTime from, @Param("to") LocalDateTime to);
}
