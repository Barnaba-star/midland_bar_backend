package com.midland.bar.Bar.Repository;

import com.midland.bar.Bar.Model.SalesOpened;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;

@Repository
public interface SalesOpenedRepository extends JpaRepository<SalesOpened, String> {
    /** Bills noted "paid by phone" in [from, to), newest first - cancelled ones left out. */
    @org.springframework.data.jpa.repository.Query("SELECT s FROM SalesOpened s WHERE s.branchUid = :branchUID AND s.paymentNoteMethod IS NOT NULL " +
            "AND s.paymentNoteAt >= :from AND s.paymentNoteAt < :to AND (s.paymentStatus IS NULL OR s.paymentStatus <> 'CANCELLED') ORDER BY s.paymentNoteAt DESC")
    java.util.List<SalesOpened> findPaymentNotes(@org.springframework.data.repository.query.Param("branchUID") String branchUID,
                                                 @org.springframework.data.repository.query.Param("from") java.time.LocalDateTime from,
                                                 @org.springframework.data.repository.query.Param("to") java.time.LocalDateTime to);

    /**
     * Every unpaid bill in the branch, whatever day it was opened - an
     * unpaid bill from last night still holds its code and still owes.
     */
    @Query("SELECT s FROM SalesOpened s WHERE s.branchUid = :branchUID AND s.paymentStatus = 'PENDING' ORDER BY s.salesCode")
    List<SalesOpened> findOpenBills(@Param("branchUID") String branchUID);

    /** A loyalty customer's unpaid bills in the branch - they count once paid. */
    @Query("SELECT s FROM SalesOpened s WHERE s.branchUid = :branchUID AND s.loyaltyCustomerUid = :customerUid AND s.paymentStatus = 'PENDING'")
    List<SalesOpened> findOpenBillsByLoyaltyCustomer(@Param("customerUid") String customerUid, @Param("branchUID") String branchUID);

    /** A staff member's unpaid bills, for Staff Sell. */
    @Query("SELECT s FROM SalesOpened s WHERE s.branchUid = :branchUID AND s.staffUid = :staffUid AND s.paymentStatus = 'PENDING' ORDER BY s.salesCode")
    List<SalesOpened> findOpenBillsByStaff(@Param("staffUid") String staffUid, @Param("branchUID") String branchUID);

    /** The staff member sent their handover and the cashier has not taken all of it yet. */
    @Query("SELECT COUNT(s) > 0 FROM SalesOpened s WHERE s.branchUid = :branchUID AND s.staffUid = :staffUid AND s.paymentStatus = 'PENDING' AND s.handoverSentAt IS NOT NULL")
    boolean handoverWaiting(@Param("staffUid") String staffUid, @Param("branchUID") String branchUID);

    /** Unpaid bills per staff member: [staffCode, staffName, bills, amount]. Null code = opened on the Sales page. */
    @Query("SELECT s.staffCode, s.staffName, COUNT(s), COALESCE(SUM(s.bill), 0) FROM SalesOpened s WHERE s.branchUid = :branchUID AND s.paymentStatus = 'PENDING' GROUP BY s.staffCode, s.staffName")
    List<Object[]> openBillsByStaff(@Param("branchUID") String branchUID);

    /** Codes held by unpaid bills in the branch - a new staff bill takes the first free K1-n. */
    @Query("SELECT s.salesCode FROM SalesOpened s WHERE s.branchUid = :branchUID AND s.paymentStatus = 'PENDING' AND s.salesCode IS NOT NULL")
    List<String> findOpenBillCodes(@Param("branchUID") String branchUID);

    /** The bill, locked until the transaction ends - for paying it. */
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT s FROM SalesOpened s WHERE s.uid = :uid AND s.branchUid = :branchUID")
    java.util.Optional<SalesOpened> findForUpdate(@Param("uid") String uid, @Param("branchUID") String branchUID);

    @Query("SELECT s FROM SalesOpened s WHERE s.branchUid = :branchUID AND s.paymentStatus='PENDING' AND s.createdAt=:date ")
    List<SalesOpened> salesOpenedList(String branchUID, LocalDate date);
    @Query("""
    SELECT s
    FROM SalesOpened s
    WHERE s.branchUid = :branchUID
      AND s.createdAt >= :startDate
      AND s.createdAt < :endDate
      AND (s.isActive IS NULL OR s.isActive = true)
""")
    List<SalesOpened> salesOpenedListByStatus(
            @Param("branchUID") String branchUID,
            @Param("startDate") LocalDate startDate,
            @Param("endDate") LocalDate endDate
    );

    // Sales still open and unpaid. Not scoped to today on purpose - a bill
    // left from last week is exactly the one worth chasing.
    @Query("SELECT COUNT(s) FROM SalesOpened s WHERE s.branchUid = :branchUID AND s.paymentStatus = 'PENDING'")
    long countPendingBills(@Param("branchUID") String branchUID);

    @Query("""
            SELECT COALESCE(SUM(COALESCE(s.bill,0) - COALESCE(s.paidAmount,0)), 0)
            FROM SalesOpened s
            WHERE s.branchUid = :branchUID AND s.paymentStatus = 'PENDING'
            """)
    long pendingBillsAmount(@Param("branchUID") String branchUID);

    /** A bill by its own QR token (any branch - the token is the key). */
    @Query("SELECT s FROM SalesOpened s WHERE s.customerToken = :token AND s.isActive = true")
    java.util.Optional<SalesOpened> findByCustomerToken(@Param("token") String token);

    /** Bills in a branch by their number (MK-1), newest first - the customers' window's bill copy. */
    @Query("SELECT s FROM SalesOpened s WHERE UPPER(s.salesCode) = UPPER(:code) AND s.branchUid = :branchUID " +
           "AND s.isActive = true AND s.createdAt >= :since ORDER BY s.createdAt DESC")
    List<SalesOpened> findRecentByCode(@Param("code") String code, @Param("branchUID") String branchUID,
                                       @Param("since") java.time.LocalDate since);

    /** A waiter's unpaid bill for a table (customers' window orders keep landing on it). */
    @Query("SELECT s FROM SalesOpened s WHERE s.tableUid = :tableUid AND s.staffUid = :staffUid AND s.branchUid = :branchUID " +
           "AND s.isActive = true AND s.paymentStatus = 'PENDING' ORDER BY s.createdAt DESC")
    List<SalesOpened> findOpenForTable(@Param("tableUid") String tableUid, @Param("staffUid") String staffUid, @Param("branchUID") String branchUID);

    /** The bills an agent's code is on since a day, newest first (owner, 2026-12-09). */
    @Query("SELECT so FROM SalesOpened so WHERE so.referrerUid = :uid AND so.createdAt >= :from AND (so.status IS NULL OR so.status <> 'CANCELLED') ORDER BY so.createdAt DESC, so.salesCode DESC")
    java.util.List<SalesOpened> findByReferrerSince(@Param("uid") String uid, @Param("from") java.time.LocalDate from);
}
