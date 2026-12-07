package com.midland.bar.Bar.Approval;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import jakarta.persistence.LockModeType;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface SpendRequestRepository extends JpaRepository<SpendRequest, String> {

    @Query("SELECT r FROM SpendRequest r WHERE r.branchUid = :b AND r.isActive = true AND r.status = 'PENDING' ORDER BY r.requestedAt")
    List<SpendRequest> findPending(@Param("b") String branchUid);

    @Query("SELECT r FROM SpendRequest r WHERE r.branchUid = :b AND r.isActive = true AND (r.status = 'PENDING' OR r.decidedAt >= :since) ORDER BY r.requestedAt DESC")
    List<SpendRequest> findRecent(@Param("b") String branchUid, @Param("since") LocalDateTime since);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM SpendRequest r WHERE r.uid = :uid AND r.branchUid = :b AND r.isActive = true")
    Optional<SpendRequest> findForUpdate(@Param("uid") String uid, @Param("b") String branchUid);
}
