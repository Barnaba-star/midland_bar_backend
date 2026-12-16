package com.midland.bar.Bar.Table;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface TableCallRepository extends JpaRepository<TableCall, String> {

    /** Open calls of a branch, oldest first, from the last few hours only. */
    @Query("SELECT c FROM TableCall c WHERE c.branchUid = :branchUID AND c.isActive = true AND c.doneAt IS NULL AND c.calledAt >= :since ORDER BY c.calledAt")
    List<TableCall> findOpen(@Param("branchUID") String branchUID, @Param("since") LocalDateTime since);

    @Query("SELECT c FROM TableCall c WHERE c.tableUid = :tableUid AND c.kind = :kind AND c.isActive = true AND c.doneAt IS NULL AND c.calledAt >= :since")
    Optional<TableCall> findOpenFor(@Param("tableUid") String tableUid, @Param("kind") String kind, @Param("since") LocalDateTime since);

    /** The same transaction reference already claimed in this branch (not turned down) - a copied SMS. */
    @Query("SELECT COUNT(c) FROM TableCall c WHERE c.branchUid = :branchUID AND c.kind IN ('PAID', 'ASANTE') AND c.isActive = true "
            + "AND LOWER(c.payRef) = LOWER(:ref) AND c.calledAt >= :since AND (c.outcome IS NULL OR c.outcome <> 'REJECTED')")
    long countRefUsed(@Param("branchUID") String branchUID, @Param("ref") String ref, @Param("since") LocalDateTime since);

    /** Thank-yous the cashier confirmed for a branch since a day, newest first (Asante, owner 2026-12-15). */
    @Query("SELECT c FROM TableCall c WHERE c.branchUid = :branchUID AND c.kind = 'ASANTE' AND c.isActive = true "
            + "AND c.outcome = 'CONFIRMED' AND c.calledAt >= :since ORDER BY c.calledAt DESC")
    List<TableCall> findAsante(@Param("branchUID") String branchUID, @Param("since") LocalDateTime since);

    /** Confirmed thank-yous the bar has not handed to the waiter yet - any date. */
    @Query("SELECT c FROM TableCall c WHERE c.branchUid = :branchUID AND c.kind = 'ASANTE' AND c.isActive = true "
            + "AND c.outcome = 'CONFIRMED' AND c.tipPaidAt IS NULL ORDER BY c.calledAt")
    List<TableCall> findAsanteOwed(@Param("branchUID") String branchUID);

    /** Thank-yous confirmed for one bill (shown on its receipt). */
    @Query("SELECT c FROM TableCall c WHERE c.billUid = :billUid AND c.kind = 'ASANTE' AND c.isActive = true AND c.outcome = 'CONFIRMED'")
    List<TableCall> findAsanteOfBill(@Param("billUid") String billUid);

    @Query("SELECT c FROM TableCall c WHERE c.uid = :uid AND c.branchUid = :branchUID AND c.isActive = true")
    Optional<TableCall> findInBranch(@Param("uid") String uid, @Param("branchUID") String branchUID);
}
