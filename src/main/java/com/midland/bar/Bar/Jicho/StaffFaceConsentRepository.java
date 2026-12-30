package com.midland.bar.Bar.Jicho;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface StaffFaceConsentRepository extends JpaRepository<StaffFaceConsent, String> {
    Optional<StaffFaceConsent> findByBranchUidAndStaffUid(String branchUid, String staffUid);

    List<StaffFaceConsent> findByBranchUid(String branchUid);
}
