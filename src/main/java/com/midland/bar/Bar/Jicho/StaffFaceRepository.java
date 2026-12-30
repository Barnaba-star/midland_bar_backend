package com.midland.bar.Bar.Jicho;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface StaffFaceRepository extends JpaRepository<StaffFace, String> {
    List<StaffFace> findByBranchUidOrderByCreatedAtAsc(String branchUid);

    List<StaffFace> findByBranchUidAndStaffUidOrderByCreatedAtAsc(String branchUid, String staffUid);

    long countByBranchUidAndStaffUidAndSourceKeyIsNull(String branchUid, String staffUid);

    long countByBranchUidAndStaffUidAndSourceKeyIsNotNull(String branchUid, String staffUid);

    List<StaffFace> findByBranchUidAndSourceKey(String branchUid, String sourceKey);
}
