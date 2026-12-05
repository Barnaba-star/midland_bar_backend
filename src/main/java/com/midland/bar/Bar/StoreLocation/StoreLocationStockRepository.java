package com.midland.bar.Bar.StoreLocation;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface StoreLocationStockRepository extends JpaRepository<StoreLocationStock, String> {

    @Query("SELECT s FROM StoreLocationStock s WHERE s.branchUid = :b AND s.serviceUid = :service AND s.isActive = true")
    List<StoreLocationStock> findForService(@Param("b") String branchUid, @Param("service") String serviceUid);

    @Query("SELECT s FROM StoreLocationStock s WHERE s.branchUid = :b AND s.isActive = true")
    List<StoreLocationStock> findAllInBranch(@Param("b") String branchUid);
}
