package com.midland.bar.Bar.Burudani;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface BurudaniRepository extends JpaRepository<BurudaniSetting, String> {
    @Query("SELECT s FROM BurudaniSetting s WHERE s.branchUid = :branchUID AND s.isActive = true")
    Optional<BurudaniSetting> findInBranch(@Param("branchUID") String branchUID);

    @Query("SELECT s FROM BurudaniSetting s WHERE s.tvToken = :token AND s.isActive = true")
    Optional<BurudaniSetting> findByToken(@Param("token") String token);
}
