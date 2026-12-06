package com.midland.bar.Bar.StoreLocation;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;

public interface StoreLocationMoveRepository extends JpaRepository<StoreLocationMove, String> {

    /** Moves since a time (to the end of the period and on, for the opening balance). */
    @Query("SELECT m FROM StoreLocationMove m WHERE m.branchUid = :b AND m.isActive = true AND m.movedAt >= :from")
    List<StoreLocationMove> findSince(@Param("b") String branchUid, @Param("from") LocalDateTime from);
}
