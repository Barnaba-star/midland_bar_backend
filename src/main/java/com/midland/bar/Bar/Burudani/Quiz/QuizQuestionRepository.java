package com.midland.bar.Bar.Burudani.Quiz;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface QuizQuestionRepository extends JpaRepository<QuizQuestion, String> {
    @Query("SELECT q FROM QuizQuestion q WHERE q.gameUid = :game AND q.isActive = true ORDER BY q.idx")
    List<QuizQuestion> ofGame(@Param("game") String game);
}
