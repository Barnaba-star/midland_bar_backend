package com.midland.bar.Bar.Jicho;

import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;

public interface JichoLookRepository extends JpaRepository<JichoLook, String> {
    List<JichoLook> findByBranchUidAndDayOrderByUidAsc(String branchUid, LocalDate day);

    List<JichoLook> findByBranchUidAndStaffUid(String branchUid, String staffUid);

    List<JichoLook> findByBranchUidAndSourceKey(String branchUid, String sourceKey);

    List<JichoLook> findByDayBefore(LocalDate day);
}
