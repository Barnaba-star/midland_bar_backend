package com.midland.bar.Bar.Area;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface BarAreaRepository extends JpaRepository<BarArea, String> {

    @Query("SELECT a FROM BarArea a WHERE a.branchUid = :b AND a.isActive = true ORDER BY a.sortOrder, a.name")
    List<BarArea> findAllInBranch(@Param("b") String branchUid);

    @Query("SELECT a FROM BarArea a WHERE a.uid = :uid AND a.branchUid = :b AND a.isActive = true")
    Optional<BarArea> findInBranch(@Param("uid") String uid, @Param("b") String branchUid);
}
