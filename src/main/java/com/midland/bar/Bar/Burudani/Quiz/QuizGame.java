package com.midland.bar.Bar.Burudani.Quiz;

import com.midland.bar.Utils.TenantEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * Chemsha Bongo in Burudani (owner, 2026-11-28): a round of questions from
 * Open Trivia DB. The owner starts it and moves question by question;
 * customers answer from their bill's QR window; the TV shows the question and
 * who leads. The owner gives the prize by hand - the system names the winner.
 */
@Entity
@Getter
@Setter
@NoArgsConstructor
@Table(name = "bar_quiz_games", indexes = @Index(name = "idx_bar_quiz_games_branch", columnList = "branch_uid"))
public class QuizGame extends TenantEntity {
    public static final String READY = "READY";
    public static final String LIVE = "LIVE";
    public static final String ENDED = "ENDED";

    @Column(name = "title", length = 80) private String title;
    @Column(name = "prize", length = 120) private String prize;
    @Column(name = "status", length = 10) private String status = READY;
    /** Seconds to answer each question. */
    @Column(name = "seconds") private Integer seconds = 30;
    @Column(name = "question_count") private Integer questionCount;
    @Column(name = "category_name", length = 60) private String categoryName;
    @Column(name = "difficulty", length = 10) private String difficulty;
    /** Index of the question on screen, -1 before the start. */
    @Column(name = "current_index") private Integer currentIndex = -1;
    @Column(name = "question_started_at") private LocalDateTime questionStartedAt;
    @Column(name = "started_at") private LocalDateTime startedAt;
    @Column(name = "ended_at") private LocalDateTime endedAt;
    @Column(name = "made_at") private LocalDateTime madeAt;
    @Column(name = "winner_name", length = 40) private String winnerName;
    @Column(name = "winner_table", length = 80) private String winnerTable;
    @Column(name = "prize_given") private Boolean prizeGiven = false;
}
