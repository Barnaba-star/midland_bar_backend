package com.midland.bar.Bar.Jicho;

import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

interface JichoPairCodeRepository extends JpaRepository<JichoPairCode, String> {
    Optional<JichoPairCode> findFirstByCodeAndUsedFalseAndExpiresAtAfter(String code, LocalDateTime now);

    boolean existsByCodeAndUsedFalseAndExpiresAtAfter(String code, LocalDateTime now);
}

interface JichoDeviceRepository extends JpaRepository<JichoDevice, String> {
    Optional<JichoDevice> findByDeviceKeyAndActiveTrue(String key);

    boolean existsByDeviceKey(String key);

    List<JichoDevice> findByBranchUidAndActiveTrueOrderByCreatedAtAsc(String branchUid);

    List<JichoDevice> findByActiveTrue();
}

interface JichoCameraRepository extends JpaRepository<JichoCamera, String> {
    List<JichoCamera> findByBranchUidAndActiveTrueOrderByCreatedAtAsc(String branchUid);
}

interface JichoEventRepository extends JpaRepository<JichoEvent, String> {
    boolean existsByEventId(String eventId);

    Optional<JichoEvent> findByBranchUidAndEventId(String branchUid, String eventId);

    List<JichoEvent> findTop200ByBranchUidAndCreatedAtBetweenOrderByCreatedAtDesc(String branchUid, LocalDateTime from, LocalDateTime to);

    List<JichoEvent> findTop100ByBranchUidAndSuspiciousTrueOrderByCreatedAtDesc(String branchUid);

    long countByBranchUidAndSuspiciousTrueAndCreatedAtAfter(String branchUid, LocalDateTime after);
}
