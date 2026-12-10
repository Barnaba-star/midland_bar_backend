package com.midland.bar.Bar.Repository;

import com.midland.bar.Bar.Model.StaffCommissions;
import com.midland.bar.Bar.Projection.BarProjection;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

@Repository
public interface StaffCommissionsRepository extends JpaRepository<StaffCommissions, String> {


    @Query("""
                SELECT s
                FROM StaffCommissions s
                WHERE s.barStaff.uid = :staffUid
                  AND s.branchUid = :branchUid
                  AND s.createdAt = :date
            """)
    Optional<StaffCommissions> findCommission(@Param("staffUid") String staffUid, @Param("branchUid") String branchUid, @Param("date") LocalDate date);

    /** Commission earned on sales per staff member per day (Jack Point bonuses left out): [staffUid, day, amount]. */
    @Query("""
                SELECT s.barStaff.uid, s.createdAt, SUM(COALESCE(s.totalAmount, 0) - COALESCE(s.bonusAmount, 0))
                FROM StaffCommissions s
                WHERE s.branchUid = :branchUid AND s.isActive = true
                  AND s.createdAt >= :from AND s.createdAt <= :to
                GROUP BY s.barStaff.uid, s.createdAt
            """)
    List<Object[]> earnedByDay(@Param("branchUid") String branchUid, @Param("from") LocalDate from, @Param("to") LocalDate to);

    @Query("""
    SELECT
        s.uid AS uid,
        s.totalAmount AS totalAmount,
        s.payedAmount AS paidAmount,
        s.remainingAmount AS remainingAmount,
        COALESCE(s.lossAmount, 0) AS lossAmount,
        COALESCE(s.bonusAmount, 0) AS bonusAmount,
        s.createdAt AS date,
        s.barStaff.firstName AS firstName,
        s.barStaff.middleName AS middleName,
        s.barStaff.lastName AS lastName,
        s.barStaff.barCategory AS barCategory,
        s.weekDate AS weekDate,

        CASE
            WHEN s.remainingAmount < 0
                THEN 'OWES'
            WHEN s.remainingAmount = 0
                THEN 'PAID'
            WHEN s.payedAmount = 0
                THEN 'NOT PAID'
            ELSE 'PARTIAL'
        END AS status

    FROM StaffCommissions s

    WHERE s.branchUid = :branchUid
      AND s.createdAt >= :startDate
      AND s.createdAt <= :endDate

    ORDER BY s.barStaff.firstName ASC
""")
    Page<BarProjection> findStaffCommissionPage(
            Pageable pageable,
            @Param("branchUid") String branchUid,
            @Param("startDate") LocalDate startDate,
            @Param("endDate") LocalDate endDate

    );

    /** One row per staff member over the range: the days added together. */
    @Query("""
    SELECT
        s.barStaff.uid AS staffUid,
        s.barStaff.firstName AS firstName,
        s.barStaff.middleName AS middleName,
        s.barStaff.lastName AS lastName,
        s.barStaff.barCategory AS barCategory,
        s.barStaff.staffCode AS staffCode,
        s.barStaff.phoneNumber AS phoneNumber,
        s.barStaff.referrer AS referrer,
        s.barStaff.idNumber AS idNumber,
        COUNT(DISTINCT s.createdAt) AS days,
        SUM(COALESCE(s.totalAmount, 0)) AS totalAmount,
        SUM(COALESCE(s.lossAmount, 0)) AS lossAmount,
        SUM(COALESCE(s.bonusAmount, 0)) AS bonusAmount,
        SUM(COALESCE(s.payedAmount, 0)) AS paidAmount,
        SUM(COALESCE(s.remainingAmount, 0)) AS remainingAmount
    FROM StaffCommissions s
    WHERE s.branchUid = :branchUid
      AND s.createdAt >= :startDate
      AND s.createdAt <= :endDate
    GROUP BY s.barStaff.uid, s.barStaff.firstName, s.barStaff.middleName, s.barStaff.lastName, s.barStaff.barCategory, s.barStaff.staffCode, s.barStaff.phoneNumber, s.barStaff.referrer, s.barStaff.idNumber
    ORDER BY s.barStaff.firstName ASC
""")
    List<com.midland.bar.Bar.Projection.StaffCommissionTotalProjection> findStaffCommissionTotals(
            @Param("branchUid") String branchUid,
            @Param("startDate") LocalDate startDate,
            @Param("endDate") LocalDate endDate);

    /** A staff member's days in the range still owed something, oldest first - paid in that order. */
    @Query("""
    SELECT s FROM StaffCommissions s
    WHERE s.barStaff.uid = :staffUid
      AND s.branchUid = :branchUid
      AND s.createdAt >= :startDate
      AND s.createdAt <= :endDate
      AND s.remainingAmount > 0
    ORDER BY s.createdAt ASC
""")
    List<StaffCommissions> findOwedDays(@Param("staffUid") String staffUid,
                                        @Param("branchUid") String branchUid,
                                        @Param("startDate") LocalDate startDate,
                                        @Param("endDate") LocalDate endDate);


    @Query("""
    SELECT s
    FROM StaffCommissions s

    WHERE s.branchUid = :branchUid
      AND s.createdAt >= :startDate
      AND s.createdAt <= :endDate
      AND s.barStaff.firstName = :firstName
      AND s.barStaff.middleName = :middleName
      AND s.barStaff.lastName = :lastName

    ORDER BY s.createdAt DESC
""")
    List<StaffCommissions> findStaffCommissionListForPayment(
            @Param("branchUid") String branchUid,
            @Param("startDate") LocalDate startDate,
            @Param("endDate") LocalDate endDate,
            @Param("firstName") String firstName,
            @Param("middleName") String middleName,
            @Param("lastName") String lastName
    );


    /** One staff member's days in a range, newest first - their own app (owner, 2026-11-14). */
    @Query("""
    SELECT s FROM StaffCommissions s
    WHERE s.barStaff.uid = :staffUid AND s.branchUid = :branchUid AND s.isActive = true
      AND s.createdAt >= :from AND s.createdAt <= :to
    ORDER BY s.createdAt DESC
""")
    List<StaffCommissions> findStaffDays(@Param("staffUid") String staffUid, @Param("branchUid") String branchUid,
                                         @Param("from") LocalDate from, @Param("to") LocalDate to);
}
