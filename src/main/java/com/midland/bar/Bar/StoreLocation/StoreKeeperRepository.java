package com.midland.bar.Bar.StoreLocation;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface StoreKeeperRepository extends JpaRepository<StoreKeeper, String> {

    @Query("SELECT k FROM StoreKeeper k WHERE k.branchUid = :b AND k.isActive = true")
    List<StoreKeeper> findAllInBranch(@Param("b") String branchUid);

    @Query("SELECT k FROM StoreKeeper k WHERE k.branchUid = :b AND k.userUid = :u AND k.isActive = true")
    List<StoreKeeper> findForUser(@Param("b") String branchUid, @Param("u") String userUid);
}
