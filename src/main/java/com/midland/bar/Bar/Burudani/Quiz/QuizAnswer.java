package com.midland.bar.Bar.Burudani.Quiz;

import com.midland.bar.Utils.TenantEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

/** A player's answer to one question - one each; points = 10 when right + up to 5 for speed. */
@Entity
@Getter
@Setter
@NoArgsConstructor
@Table(name = "bar_quiz_answers", indexes = @Index(name = "idx_bar_quiz_a_game", columnList = "game_uid, question_uid"))
public class QuizAnswer extends TenantEntity {
    @Column(name = "game_uid", length = 40) private String gameUid;
    @Column(name = "question_uid", length = 40) private String questionUid;
    @Column(name = "player_key", length = 60) private String playerKey;
    @Column(name = "choice") private Integer choice;
    @Column(name = "correct") private Boolean correct;
    @Column(name = "points") private Integer points;
    @Column(name = "millis") private Long millis;
    @Column(name = "answered_at") private LocalDateTime answeredAt;
}
