package com.midland.bar.Bar.Cut;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.midland.bar.Utils.TenantEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * Meat cut and counted (owner, 2026-11-14): "kilo 10 of the 20 bought were
 * cut into 30 portions, 40 mishkaki and 15 pande". The kilos leave the raw
 * stock and the counted pieces go into theirs, so sales take from what was
 * really cut rather than from a guess of how many come from a kilo.
 * Never edited - a wrong one is put right with a stock correction.
 */
@Entity
@Getter
@Setter
@NoArgsConstructor
@Table(name = "stock_cuts", indexes = {
        @Index(name = "idx_stock_cuts_branch", columnList = "branch_uid"),
        @Index(name = "idx_stock_cuts_raw", columnList = "raw_uid")
})
public class StockCut extends TenantEntity {
    private static final ObjectMapper JSON = new ObjectMapper();

    @Column(name = "raw_uid", length = 64)
    private String rawUid;

    @Column(name = "raw_name")
    private String rawName;

    /** Taken off the raw stock, in its smallest measure (grams for meat bought by the kilo). */
    @Column(name = "units_used")
    private Integer unitsUsed;

    /** The same, as words: "10 Kilo", "2 Kilo + 500 Gramu". */
    @Column(name = "used_text", length = 80)
    private String usedText;

    @Column(name = "raw_before")
    private Integer rawBefore;

    @Column(name = "raw_after")
    private Integer rawAfter;

    /** What the raw taken out cost, spread over the pieces. */
    @Column(name = "cost_value")
    private Long costValue;

    /** Each piece: uid, name, count, before, after, cost, min, max (usual per buying unit). */
    @JsonIgnore
    @Column(name = "pieces", columnDefinition = "TEXT")
    private String piecesJson;

    /**
     * True when the pieces counted, at their usual number per kilo, do not
     * add up to the weight used - cut too big or too small, or some missing.
     */
    @Column(name = "off_range")
    private Boolean offRange;

    /**
     * The weight (in buying units, kilos) the counted pieces would usually
     * take, low and high; null when a piece has no usual range.
     */
    @Column(name = "usual_low")
    private Double usualLow;

    @Column(name = "usual_high")
    private Double usualHigh;

    @Column(name = "note", length = 500)
    private String note;

    @Column(name = "cut_by")
    private String cutBy;

    @Column(name = "cut_by_name")
    private String cutByName;

    @Column(name = "cut_at")
    private LocalDateTime cutAt;

    public List<Map<String, Object>> getPieces() {
        if (piecesJson == null || piecesJson.isBlank())
            return List.of();
        try {
            return JSON.readValue(piecesJson, new TypeReference<List<Map<String, Object>>>() {});
        } catch (Exception e) {
            return List.of();
        }
    }
}
