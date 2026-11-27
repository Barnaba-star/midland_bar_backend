package com.midland.bar.Bar.Burudani;

import com.midland.bar.Utils.TenantEntity;
import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Burudani TV (owner, 2026-11-27): what the bar's TV shows customers - live
 * football from the owner's own API key, today's games, offers running now and
 * a message running along the bottom. One row per branch; the TV opens
 * /tv/<tvToken> with no login.
 */
@Entity
@Getter
@Setter
@NoArgsConstructor
@Table(name = "bar_burudani", indexes = {
        @Index(name = "idx_bar_burudani_branch", columnList = "branch_uid"),
        @Index(name = "idx_bar_burudani_token", columnList = "tv_token", unique = true)})
public class BurudaniSetting extends TenantEntity {
    /** API-Football (api-sports.io) key - never sent back whole. */
    @JsonIgnore
    @Column(name = "football_key", length = 200) private String footballKey;
    /** League ids, comma separated (39 = Premier League...). */
    @Column(name = "leagues", length = 400) private String leagues;
    @Column(name = "message", length = 500) private String message;
    @Column(name = "tv_token", length = 16) private String tvToken;
    @Column(name = "show_offers") private Boolean showOffers = true;
    @Column(name = "show_football") private Boolean showFootball = true;
}
