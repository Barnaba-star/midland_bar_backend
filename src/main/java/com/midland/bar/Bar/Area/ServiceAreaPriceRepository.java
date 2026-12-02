package com.midland.bar.Bar.Area;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface ServiceAreaPriceRepository extends JpaRepository<ServiceAreaPrice, String> {

    @Query("SELECT p FROM ServiceAreaPrice p WHERE p.branchUid = :b AND p.isActive = true")
    List<ServiceAreaPrice> findAllInBranch(@Param("b") String branchUid);

    @Query("SELECT p FROM ServiceAreaPrice p WHERE p.serviceUid = :s AND p.isActive = true")
    List<ServiceAreaPrice> findForService(@Param("s") String serviceUid);

    @Query("SELECT p FROM ServiceAreaPrice p WHERE p.serviceUid = :s AND p.areaUid = :a AND p.isActive = true")
    Optional<ServiceAreaPrice> find(@Param("s") String serviceUid, @Param("a") String areaUid);
}
