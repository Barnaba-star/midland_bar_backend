package com.midland.bar.Bar.Cut;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;

public interface StockCutRepository extends JpaRepository<StockCut, String> {

    @Query("SELECT c FROM StockCut c WHERE c.isActive = true AND c.branchUid = :branch "
            + "AND (:raw IS NULL OR c.rawUid = :raw) AND c.cutAt >= :from AND c.cutAt < :to ORDER BY c.cutAt DESC")
    Page<StockCut> findInBranch(@Param("branch") String branch, @Param("raw") String raw,
                                @Param("from") LocalDateTime from, @Param("to") LocalDateTime to, Pageable pageable);
}
