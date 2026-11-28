package com.midland.bar.Bar.Burudani.Quiz;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface QuizAnswerRepository extends JpaRepository<QuizAnswer, String> {
    @Query("SELECT a FROM QuizAnswer a WHERE a.gameUid = :game AND a.isActive = true")
    List<QuizAnswer> ofGame(@Param("game") String game);

    @Query("SELECT a FROM QuizAnswer a WHERE a.questionUid = :question AND a.playerKey = :key AND a.isActive = true")
    Optional<QuizAnswer> find(@Param("question") String question, @Param("key") String key);
}
