package com.midland.bar.Bar.Burudani.Quiz;

import com.midland.bar.Utils.TenantEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

/** Someone playing a game from a QR window: the name they typed and where they sit. */
@Entity
@Getter
@Setter
@NoArgsConstructor
@Table(name = "bar_quiz_players", indexes = @Index(name = "idx_bar_quiz_p_game", columnList = "game_uid, player_key"))
public class QuizPlayer extends TenantEntity {
    @Column(name = "game_uid", length = 40) private String gameUid;
    /** The QR's table uid ('B:<bill>' for a bill's own QR). */
    @Column(name = "player_key", length = 60) private String playerKey;
    @Column(name = "name", length = 40) private String name;
    @Column(name = "table_name", length = 80) private String tableName;
    @Column(name = "joined_at") private LocalDateTime joinedAt;
}
