package com.midland.bar.Notification.Push;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.List;

public interface NoticePhoneRepository extends JpaRepository<NoticePhone, String> {
    /** Only phones of people who may still sign in: a blocked or removed user hears nothing more. */
    @Query("""
            select p from NoticePhone p where p.userUid in :uids and exists (
              select 1 from User u where u.uid = p.userUid and u.isActive = true
                and (u.isBlocked is null or u.isBlocked = false))""")
    List<NoticePhone> findToTell(@Param("uids") Collection<String> uids);

    @Modifying
    @Transactional
    @Query("delete from NoticePhone p where p.token in :tokens")
    void forget(@Param("tokens") Collection<String> tokens);

    @Modifying
    @Transactional
    @Query("delete from NoticePhone p where p.token = :token and p.userUid = :uid")
    void forgetOwn(@Param("token") String token, @Param("uid") String uid);
}
