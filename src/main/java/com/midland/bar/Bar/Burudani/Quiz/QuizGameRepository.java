package com.midland.bar.Bar.Burudani.Quiz;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;

public interface QuizGameRepository extends JpaRepository<QuizGame, String> {
    @Query("SELECT g FROM QuizGame g WHERE g.branchUid = :branch AND g.isActive = true AND g.madeAt >= :since ORDER BY g.madeAt DESC")
    List<QuizGame> recent(@Param("branch") String branch, @Param("since") LocalDateTime since);

    @Query("SELECT g FROM QuizGame g WHERE g.branchUid = :branch AND g.isActive = true AND g.status = 'LIVE' ORDER BY g.startedAt DESC")
    List<QuizGame> live(@Param("branch") String branch);
}
