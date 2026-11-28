package com.midland.bar.Bar.Burudani.Quiz;

import com.midland.bar.Utils.TenantEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** One question of a game: the text, four answers (JSON list) and which is right. */
@Entity
@Getter
@Setter
@NoArgsConstructor
@Table(name = "bar_quiz_questions", indexes = @Index(name = "idx_bar_quiz_q_game", columnList = "game_uid"))
public class QuizQuestion extends TenantEntity {
    @Column(name = "game_uid", length = 40) private String gameUid;
    @Column(name = "idx") private Integer idx;
    @Column(name = "text", length = 1000) private String text;
    @Column(name = "options_json", length = 2000) private String optionsJson;
    @Column(name = "correct") private Integer correct;
    @Column(name = "category", length = 80) private String category;
    @Column(name = "difficulty", length = 10) private String difficulty;
}
