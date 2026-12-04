package com.midland.bar.Bar.Repository;

import com.midland.bar.Bar.Model.BarServiceEntity;
import com.midland.bar.Bar.Projection.BarProjection;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
/*
 * The low-stock level from Settings > Config counts packs: at 5, a 24-crate
 * product is low from 120 bottles down, one sold singly from 5 units down.
 */
public interface BarServiceRepository extends JpaRepository<BarServiceEntity, String> {
    // First stock item, or among the others (JSON holding its uid).
    // isActive is spelled out in the list queries here: TenantEntity's
    // @Where sits on a @MappedSuperclass, which Hibernate 6 ignores, so a
    // deleted (set aside) service would otherwise stay in every list.
    @Query("SELECT s FROM BarServiceEntity s WHERE s.isActive = true AND (s.stockSourceUid = :stockItemUid OR s.extraIngredients LIKE CONCAT('%\"', :stockItemUid, '\"%')) AND s.branchUid = :branchUID")
    List<BarServiceEntity> findDrawingOn(@Param("stockItemUid") String stockItemUid, @Param("branchUID") String branchUID);

    /** Services that draw on a stock item - it cannot be deleted while any do. */
    @Query("SELECT COUNT(s) FROM BarServiceEntity s WHERE s.isActive = true AND (s.stockSourceUid = :stockItemUid OR s.extraIngredients LIKE CONCAT('%\"', :stockItemUid, '\"%')) AND s.branchUid = :branchUID")
    long countDrawingOn(@Param("stockItemUid") String stockItemUid, @Param("branchUID") String branchUID);

    /** Codes already taken in a branch under one prefix, for picking the next one. */
    // Native so deleted rows count too: a code, once given, is never handed
    // to something else, even after the first holder is deleted.
    @Query(value = "SELECT s.service_code FROM bar_services s WHERE s.branch_uid = :branchUID AND s.service_code LIKE CONCAT(:prefix, '-%')", nativeQuery = true)
    List<String> findCodesByPrefix(@Param("branchUID") String branchUID, @Param("prefix") String prefix);

    /** The same lookup, holding a row lock until the transaction ends - for changing the stock count. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT s FROM BarServiceEntity s WHERE s.uid=:barServiceUID AND s.branchUid=:branchUID")
    Optional<BarServiceEntity> findForUpdate(@Param("barServiceUID") String barServiceUID, @Param("branchUID") String branchUID);

    /** Stock items bought by weight and cut into counted pieces (owner, 2026-11-14). */
    @Query("SELECT s FROM BarServiceEntity s WHERE s.isActive = true AND s.cutSource = true AND s.branchUid = :branchUID ORDER BY s.serviceName")
    List<BarServiceEntity> findCutSources(@Param("branchUID") String branchUID);

    /** An active stock item of the branch by its name, any case. */
    @Query("SELECT s FROM BarServiceEntity s WHERE s.isActive = true AND s.kind = 'STOCK_ITEM' AND LOWER(s.serviceName) = LOWER(:name) AND s.branchUid = :branchUID")
    List<BarServiceEntity> findStockItemByName(@Param("branchUID") String branchUID, @Param("name") String name);

    /**
     * Every malighafi of the branch for Kugawanya (owner, 2026-12-03): stock
     * items that are not themselves a piece - cut ones first.
     */
    @Query("SELECT s FROM BarServiceEntity s WHERE s.isActive = true AND s.kind = 'STOCK_ITEM' AND s.cutFromUid IS NULL AND s.branchUid = :branchUID ORDER BY CASE WHEN s.cutSource = true THEN 0 ELSE 1 END, s.serviceName")
    List<BarServiceEntity> findRawMaterials(@Param("branchUID") String branchUID);

    /** The pieces one of those is cut into. */
    @Query("SELECT s FROM BarServiceEntity s WHERE s.isActive = true AND s.cutFromUid = :rawUid AND s.branchUid = :branchUID ORDER BY s.serviceName")
    List<BarServiceEntity> findCutPieces(@Param("rawUid") String rawUid, @Param("branchUID") String branchUID);

    /** A branch's products taken from the main office's drink catalog. */
    @Query("SELECT s FROM BarServiceEntity s WHERE s.isActive = true AND s.catalogUid IS NOT NULL AND s.branchUid = :branchUID")
    List<BarServiceEntity> findFromCatalog(@Param("branchUID") String branchUID);

    @Query("SELECT s FROM BarServiceEntity s WHERE s.uid=:barServiceUID AND s.branchUid=:branchUID")
    Optional<BarServiceEntity> findBarServiceByUID(@Param("barServiceUID") String barServiceUID, String branchUID);

    @Query("""
           SELECT s.uid AS uid, s.serviceName AS serviceName,
              s.serviceCode AS serviceCode,
              s.description AS description,
              s.price AS price,
              s.category AS category,
              s.unit AS unit,
              s.packUnit AS packUnit,
              s.unitsPerPack AS unitsPerPack,
              s.buyingPrice AS buyingPrice,
              s.stockQuantity AS stockQuantity,
              CASE WHEN s.trackStock = true
                        AND COALESCE(s.stockQuantity, 0) <= :lowStockLevel * COALESCE(s.unitsPerPack, 1)
                   THEN true ELSE false END AS lowStock,
              s.trackStock AS trackStock,
              s.kind AS kind,
              s.stockSourceUid AS stockSourceUid,
              s.unitsPerSale AS unitsPerSale,
              s.extraIngredients AS extraIngredients,
              s.unitLadder AS unitLadder,
              s.saleUnitName AS saleUnitName,
              s.barcode AS barcode,
              s.packBarcode AS packBarcode,
              s.qrCode AS qrCode, s.cutSource AS cutSource, s.cutFromUid AS cutFromUid,
              s.saleUnitCount AS saleUnitCount,
              src.unitLadder AS sourceUnitLadder,
              src.serviceName AS stockSourceName,
              src.stockQuantity AS sourceStockQuantity,
              s.status AS status,
              s.usageType AS usageType
           FROM BarServiceEntity s
           LEFT JOIN BarServiceEntity src ON src.uid = s.stockSourceUid
           WHERE s.branchUid = :branchUID AND s.isActive = true
           ORDER BY s.category, s.serviceName
           """)
    List<BarProjection> findAllBarServiceList(
            @Param("branchUID") String branchUID,
            @Param("lowStockLevel") int lowStockLevel
    );

    @Query(value = """
           SELECT s.uid AS uid, s.serviceName AS serviceName,
              s.serviceCode AS serviceCode,
              s.description AS description,
              s.price AS price,
              s.category AS category,
              s.unit AS unit,
              s.packUnit AS packUnit,
              s.unitsPerPack AS unitsPerPack,
              s.buyingPrice AS buyingPrice,
              s.stockQuantity AS stockQuantity,
              CASE WHEN s.trackStock = true
                        AND COALESCE(s.stockQuantity, 0) <= :lowStockLevel * COALESCE(s.unitsPerPack, 1)
                   THEN true ELSE false END AS lowStock,
              s.trackStock AS trackStock,
              s.kind AS kind,
              s.stockSourceUid AS stockSourceUid,
              s.unitsPerSale AS unitsPerSale,
              s.extraIngredients AS extraIngredients,
              s.unitLadder AS unitLadder,
              s.saleUnitName AS saleUnitName,
              s.barcode AS barcode,
              s.packBarcode AS packBarcode,
              s.qrCode AS qrCode, s.cutSource AS cutSource, s.cutFromUid AS cutFromUid,
              s.saleUnitCount AS saleUnitCount,
              src.unitLadder AS sourceUnitLadder,
              src.serviceName AS stockSourceName,
              src.stockQuantity AS sourceStockQuantity,
              s.status AS status,
              s.usageType AS usageType
           FROM BarServiceEntity s
           LEFT JOIN BarServiceEntity src ON src.uid = s.stockSourceUid
           WHERE s.branchUid = :branchUID AND s.isActive = true
             AND (LOWER(s.serviceName) LIKE :search ESCAPE '\\'
                  OR LOWER(COALESCE(s.serviceCode, '')) LIKE :search ESCAPE '\\'
                  OR LOWER(COALESCE(s.description, '')) LIKE :search ESCAPE '\\')
             AND (:countedOnly = false OR s.trackStock = true)
             AND (:kind = 'ALL'
                  OR (:kind = 'STOCK_ITEM' AND s.kind = 'STOCK_ITEM')
                  OR (:kind = 'SERVICE' AND (s.kind IS NULL OR s.kind <> 'STOCK_ITEM')))
             AND (:category = '' OR UPPER(COALESCE(s.category, 'DRINK')) = :category)
           ORDER BY s.category, s.serviceName
           """, countQuery = """
           SELECT COUNT(s) FROM BarServiceEntity s
           WHERE s.branchUid = :branchUID AND s.isActive = true
             AND (LOWER(s.serviceName) LIKE :search ESCAPE '\\'
                  OR LOWER(COALESCE(s.serviceCode, '')) LIKE :search ESCAPE '\\'
                  OR LOWER(COALESCE(s.description, '')) LIKE :search ESCAPE '\\')
             AND (:countedOnly = false OR s.trackStock = true)
             AND (:kind = 'ALL'
                  OR (:kind = 'STOCK_ITEM' AND s.kind = 'STOCK_ITEM')
                  OR (:kind = 'SERVICE' AND (s.kind IS NULL OR s.kind <> 'STOCK_ITEM')))
             AND (:category = '' OR UPPER(COALESCE(s.category, 'DRINK')) = :category)
           """)
    Page<BarProjection> findBarServicePage(
            Pageable pageable, @Param("branchUID") String branchUID,
            @Param("lowStockLevel") int lowStockLevel,
            @Param("search") String search,
            @Param("countedOnly") boolean countedOnly,
            @Param("kind") String kind,
            @Param("category") String category
    );

    /** Every product of the branch, services and stock items - to read recipes (which dish draws on which stock). */
    @Query("SELECT s FROM BarServiceEntity s WHERE s.branchUid = :branchUID AND s.isActive = true")
    java.util.List<BarServiceEntity> findActiveOfBranch(@Param("branchUID") String branchUID);

    /** Everything counted in the store - what a stock take goes through. */
    @Query("SELECT s FROM BarServiceEntity s WHERE s.branchUid = :branchUID AND s.isActive = true AND s.trackStock = true ORDER BY s.serviceName")
    java.util.List<BarServiceEntity> findCountable(@Param("branchUID") String branchUID);

    /** A product of the branch by its name, ignoring case and spaces at the ends - for linking a catalog drink to one made by hand. */
    @Query("SELECT s FROM BarServiceEntity s WHERE s.branchUid = :branchUid AND s.isActive = true AND LOWER(TRIM(s.serviceName)) = :name AND (s.kind IS NULL OR s.kind <> 'STOCK_ITEM')")
    java.util.List<BarServiceEntity> findByNameIgnoreCase(@Param("branchUid") String branchUid, @Param("name") String name);

    /** The branch's products made by hand (no catalog link) - read once to match a whole catalog in memory. */
    @Query("SELECT s FROM BarServiceEntity s WHERE s.branchUid = :branchUid AND s.isActive = true AND s.catalogUid IS NULL")
    java.util.List<BarServiceEntity> findHandMade(@Param("branchUid") String branchUid);

    /** Who already carries this barcode in the branch (owner, 2026-11-12). */
    @Query("SELECT s FROM BarServiceEntity s WHERE s.branchUid = :branchUid AND (s.barcode = :barcode OR s.packBarcode = :barcode OR s.qrCode = :barcode) AND s.isActive = true")
    java.util.List<BarServiceEntity> findByBarcode(@Param("branchUid") String branchUid, @Param("barcode") String barcode);

    /** Products shown to the camera at least once (owner, 2026-11-15) - matched against a new photo. */
    @Query("SELECT s FROM BarServiceEntity s WHERE s.branchUid = :branchUid AND s.isActive = true AND (s.photoWords IS NOT NULL OR s.photoColor IS NOT NULL)")
    java.util.List<BarServiceEntity> findPhotoTaught(@Param("branchUid") String branchUid);
}
