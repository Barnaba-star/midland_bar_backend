package com.midland.bar.Bar.Repository;

import com.midland.bar.Bar.Model.BarSales;
import com.midland.bar.Bar.Projection.BarProjection;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

@Repository
public interface BarSalesRepository extends JpaRepository<BarSales, String> {
    /** What a bill's lines add up to, as charged - the amount paying must cover. */
    @Query("SELECT COALESCE(SUM(COALESCE(s.lineTotal, s.unitPrice, ss.price)), 0) FROM BarSales s LEFT JOIN s.barServiceEntity ss WHERE s.salesOpened.uid = :billUid AND s.isActive = true")
    long billTotal(@org.springframework.data.repository.query.Param("billUid") String billUid);

    /** billTotal for many bills in one query: [billUid, total]. A bill with no live lines is missing. */
    @Query("SELECT s.salesOpened.uid, COALESCE(SUM(COALESCE(s.lineTotal, s.unitPrice, ss.price)), 0) FROM BarSales s LEFT JOIN s.barServiceEntity ss WHERE s.salesOpened.uid IN :billUids AND s.isActive = true GROUP BY s.salesOpened.uid")
    java.util.List<Object[]> billTotals(@org.springframework.data.repository.query.Param("billUids") java.util.Collection<String> billUids);

    /** How many live lines a bill has - an empty bill has none, whatever they cost. */
    @Query("SELECT COUNT(s) FROM BarSales s WHERE s.salesOpened.uid = :billUid AND s.isActive = true")
    long countLines(@org.springframework.data.repository.query.Param("billUid") String billUid);


    @Query("SELECT s FROM BarSales s WHERE s.uid=:uid AND s.branchUid=:branchUID")
    Optional<BarSales> findSalesByUID(String uid, String branchUID);

    @Query("""
            SELECT s.uid as uid,  s.createdAt as salesTime, so.paymentMethod as paymentName,
            so.salesCode as salesCode, so.status as status,
            st.firstName as firstName, st.middleName as middleName, st.lastName as lastName,
            ss.serviceName as serviceName, ss.serviceCode as serviceCode, ss.price as price
            FROM BarSales s LEFT JOIN s.barStaff st LEFT JOIN s.barServiceEntity ss
            LEFT JOIN SalesOpened so WHERE s.uid=:barSalesUID AND s.branchUid=:branchUID AND s.isActive=true
            """)
    Optional<BarProjection> findBarSalesByUID(String barSalesUID, String branchUID);

    @Query("""
    SELECT
        s.uid as uid,
        s.createdAt as salesTime,
        so.paymentMethod as paymentName,
        so.salesCode as salesCode,
        so.status as status,
        st.firstName as firstName,
        st.middleName as middleName,
        st.lastName as lastName,
        ss.serviceName as serviceName,
        ss.serviceCode as serviceCode,
        COALESCE(s.unitPrice, ss.price) as price,
        COALESCE(s.quantity, 1) as quantity,
        COALESCE(s.lineTotal, s.unitPrice, ss.price) as lineTotal,
        s.listPrice as listPrice,
        s.priceRuleName as priceRuleName,
        s.freeUnits as freeUnits,
        s.discountAmount as discountAmount,
        s.offerAmount as offerAmount
    FROM BarSales s
    JOIN s.salesOpened so
    LEFT JOIN s.barStaff st
    LEFT JOIN s.barServiceEntity ss
    WHERE so.uid = :barOpenUID
      AND s.branchUid = :branchUID
      AND s.isActive = true
""")
    List<BarProjection> findBarSalesList(String branchUID, String barOpenUID);

    @Query("""
    SELECT
        s.uid as uid,
        s.createdAt as salesTime,
        so.paymentMethod as paymentName,
        so.salesCode as salesCode,
        so.status as status,
        st.firstName as firstName,
        st.middleName as middleName,
        st.lastName as lastName,
        ss.serviceName as serviceName,
        ss.serviceCode as serviceCode,
        ss.price as price
    FROM BarSales s
    JOIN s.salesOpened so
    LEFT JOIN s.barStaff st
    LEFT JOIN s.barServiceEntity ss
    WHERE s.branchUid = :branchUID
      AND s.isActive = true
      AND s.status = 'ACTIVE'
      AND s.createdAt = :localDate
""")
    List<BarProjection> findBarSalesListActiveTrue(String branchUID, LocalDate localDate);

    @Query("""
           SELECT s.uid as uid,  s.createdAt as salesTime, so.paymentMethod as paymentName,
            so.salesCode as salesCode, so.status as status,
            st.firstName as firstName, st.middleName as middleName, st.lastName as lastName,
            ss.serviceName as serviceName, ss.serviceCode as serviceCode, ss.price as price
            FROM BarSales s LEFT JOIN s.barStaff st LEFT JOIN s.barServiceEntity ss
            LEFT JOIN SalesOpened so WHERE  s.branchUid=:branchUID AND s.isActive=true
           """)
    Page<BarProjection> findBarSalesPage(Pageable pageable, String branchUID);

    /** The line a given request added for a service on a bill - found by the op id that added it. */
    @Query("SELECT s.uid FROM BarSales s WHERE s.addOpId = :opId AND s.barServiceEntity.uid = :serviceUid AND s.salesOpened.uid = :billUid")
    java.util.Optional<String> findAddedBy(@org.springframework.data.repository.query.Param("opId") String opId,
                                           @org.springframework.data.repository.query.Param("serviceUid") String serviceUid,
                                           @org.springframework.data.repository.query.Param("billUid") String billUid);

    /** One product on a bill so far: [units, free units] - for buy-and-get-free offers. */
    @Query("SELECT COALESCE(SUM(b.quantity), 0), COALESCE(SUM(b.freeUnits), 0) FROM BarSales b " +
           "WHERE b.isActive = true AND b.salesOpened.uid = :billUid AND b.barServiceEntity.uid = :serviceUid")
    java.util.List<Object[]> unitsAndFreeOnBill(@org.springframework.data.repository.query.Param("billUid") String billUid,
                              @org.springframework.data.repository.query.Param("serviceUid") String serviceUid);

    /** A bill's sold lines, oldest first - for spreading a discount. */
    /** Every item sold in a period, summed per product: name, category, qty, Tsh, bills - a station's Ripoti (owner, 2026-11-22). */
    @Query("SELECT ss.serviceName, ss.category, SUM(COALESCE(s.quantity, 0)), SUM(COALESCE(s.lineTotal, COALESCE(s.unitPrice, ss.price, 0) * COALESCE(s.quantity, 0))), COUNT(DISTINCT s.salesOpened.uid) "
            + "FROM BarSales s JOIN s.barServiceEntity ss WHERE s.branchUid = :branchUID AND s.isActive = true "
            + "AND s.soldAt >= :from AND s.soldAt < :to GROUP BY ss.serviceName, ss.category")
    java.util.List<Object[]> soldPerProduct(@org.springframework.data.repository.query.Param("branchUID") String branchUID,
                                            @org.springframework.data.repository.query.Param("from") java.time.LocalDateTime from,
                                            @org.springframework.data.repository.query.Param("to") java.time.LocalDateTime to);

    /** How many bills had at least one of these products sold on them in a period. */
    @Query("SELECT COUNT(DISTINCT s.salesOpened.uid) FROM BarSales s JOIN s.barServiceEntity ss WHERE s.branchUid = :branchUID AND s.isActive = true "
            + "AND s.soldAt >= :from AND s.soldAt < :to AND ss.serviceName IN :names")
    long billsSelling(@org.springframework.data.repository.query.Param("branchUID") String branchUID,
                      @org.springframework.data.repository.query.Param("from") java.time.LocalDateTime from,
                      @org.springframework.data.repository.query.Param("to") java.time.LocalDateTime to,
                      @org.springframework.data.repository.query.Param("names") java.util.Collection<String> names);

    @Query("SELECT b FROM BarSales b WHERE b.salesOpened.uid = :billUid ORDER BY b.soldAt")
    java.util.List<BarSales> findLinesOfBill(@org.springframework.data.repository.query.Param("billUid") String billUid);
}
