package com.midland.bar.Bar.Cut;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * One kind of piece a raw stock item is cut into: Mshikaki, Portion, Pande.
 * min/max: how many usually come from one buying unit (one kilo) - optional,
 * only to point out a cut far from it.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class CutPiece {
    /** The branch's stock item for this piece; null in the catalog and for a new one. */
    private String uid;
    private String name;
    private Integer min;
    private Integer max;
    /**
     * Picked from the branch's Huduma (owner, 2026-12-03): Uji wa Ulezi is a
     * piece of Ulezi - the service then sells from this piece's stock, one a sale.
     */
    private String serviceUid;

    public CutPiece(String uid, String name, Integer min, Integer max) {
        this(uid, name, min, max, null);
    }
}
