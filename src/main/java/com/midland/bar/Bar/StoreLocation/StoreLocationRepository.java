package com.midland.bar.Bar.StoreLocation;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface StoreLocationRepository extends JpaRepository<StoreLocation, String> {

    @Query("SELECT s FROM StoreLocation s WHERE s.branchUid = :b AND s.isActive = true ORDER BY s.mainStore DESC, s.sortOrder, s.name")
    List<StoreLocation> findAllInBranch(@Param("b") String branchUid);

    @Query("SELECT s FROM StoreLocation s WHERE s.uid = :uid AND s.branchUid = :b AND s.isActive = true")
    Optional<StoreLocation> findInBranch(@Param("uid") String uid, @Param("b") String branchUid);
}
