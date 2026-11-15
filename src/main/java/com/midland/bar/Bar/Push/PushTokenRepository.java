package com.midland.bar.Bar.Push;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.List;

public interface PushTokenRepository extends JpaRepository<PushToken, String> {
    List<PushToken> findByBranchUid(String branchUid);

    List<PushToken> findByBranchUidAndStaffUid(String branchUid, String staffUid);

    @Modifying
    @Transactional
    @Query("delete from PushToken p where p.token in :tokens")
    void deleteTokens(Collection<String> tokens);
}
