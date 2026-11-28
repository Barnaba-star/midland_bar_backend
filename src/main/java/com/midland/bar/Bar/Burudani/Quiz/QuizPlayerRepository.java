package com.midland.bar.Bar.Burudani.Quiz;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface QuizPlayerRepository extends JpaRepository<QuizPlayer, String> {
    @Query("SELECT p FROM QuizPlayer p WHERE p.gameUid = :game AND p.isActive = true")
    List<QuizPlayer> ofGame(@Param("game") String game);

    @Query("SELECT p FROM QuizPlayer p WHERE p.gameUid = :game AND p.playerKey = :key AND p.isActive = true")
    Optional<QuizPlayer> find(@Param("game") String game, @Param("key") String key);
}
