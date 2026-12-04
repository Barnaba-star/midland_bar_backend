package com.midland.bar.Bar.Catalog;

import com.midland.bar.Utils.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * A drink the main office describes once for every branch (owner, 2026-11-14):
 * Castle Lite - 24 bottles to a crate, its flavour, its barcodes. A branch
 * ticks the ones it sells and only adds its own selling and buying prices,
 * which differ from branch to branch.
 */
@Entity
@Getter
@Setter
@NoArgsConstructor
@Table(name = "drink_catalog")
public class CatalogItem extends BaseEntity {

    @Column(name = "name", nullable = false, length = 120)
    private String name;

    /** Ladha: Original, Lemon, Dry... Optional. */
    @Column(name = "flavour", length = 80)
    private String flavour;

    /** The maker's brand: Coca-Cola, Serengeti, Sunquick (owner, 2026-12-04). Optional. */
    @Column(name = "brand", length = 80)
    private String brand;

    /** Aina ndogo inside the group: Beer, Soft Drink, Whisky, Juice... (owner, 2026-12-04). Optional. */
    @Column(name = "drink_type", length = 60)
    private String drinkType;

    /** Maelezo ya ladha, in words a waiter can search ("ladha ya ndimu, chachu kidogo"). Optional. */
    @Column(name = "taste", length = 500)
    private String taste;

    /** Size on the label: 375ml, 500ml, 1L. Optional. */
    @Column(name = "size", length = 40)
    private String size;

    /** DRINK, JUICE, KIPIMO for a stock item (nyama, mchele), or MAPISHI for a dish made from vipimo - see ProductCategory. */
    @Column(name = "category", length = 20)
    private String category;

    /** What is sold one at a time: Chupa, Kopo. */
    @Column(name = "unit", length = 40)
    private String unit;

    /** What it is bought in: Kreti, Katoni. Null when bought one at a time. */
    @Column(name = "pack_unit", length = 40)
    private String packUnit;

    /** Units in one pack - 24 bottles to a crate. 1 without a pack. */
    @Column(name = "units_per_pack")
    private Integer unitsPerPack;

    @Column(name = "barcode", length = 64)
    private String barcode;

    @Column(name = "pack_barcode", length = 64)
    private String packBarcode;

    /** The QR code on the label, when the drink has one beside its barcode (owner, 2026-11-14). */
    @Column(name = "qr_code", length = 255)
    private String qrCode;

    /**
     * For a KIPIMO (owner, 2026-11-14): LADDER - fixed measures, "Kilo = 50
     * Nyama, Mshikaki = 3 Nyama" - or CUT - bought by [unit] (Kilo), cut by
     * the cook and the pieces counted (see StockCut).
     */
    @Column(name = "method", length = 10)
    private String method;

    /** LADDER: the measures, smallest first. */
    @Convert(converter = com.midland.bar.Bar.Cut.LadderConverter.class)
    @Column(name = "ladder", columnDefinition = "TEXT")
    private java.util.List<com.midland.bar.Bar.Dto.LadderLevel> ladder = new java.util.ArrayList<>();

    /** CUT: the pieces it is cut into, each with how many usually come from one unit. */
    @Convert(converter = com.midland.bar.Bar.Cut.CutPiecesConverter.class)
    @Column(name = "cut_pieces", columnDefinition = "TEXT")
    private java.util.List<com.midland.bar.Bar.Cut.CutPiece> cutPieces = new java.util.ArrayList<>();

    /**
     * For a MAPISHI (owner, 2026-11-15): the vipimo one sale of the dish takes,
     * the first being its main one. A branch that takes the dish gets a
     * service drawing on its own store items of those vipimo.
     */
    @Convert(converter = RecipeConverter.class)
    @Column(name = "recipe", columnDefinition = "TEXT")
    private java.util.List<RecipePart> recipe = new java.util.ArrayList<>();

    @Column(name = "created_by", length = 64)
    private String createdBy;

    /** Huduma: the group it sits in (Vinywaji, Chakula...) - see CatalogGroup. */
    @Column(name = "group_uid", length = 64)
    private String groupUid;

    /** The name a branch's product gets: "Castle Lite 500ml", "Savanna Dry". */
    public String displayName() {
        StringBuilder b = new StringBuilder(name == null ? "" : name.trim());
        if (flavour != null && !flavour.isBlank())
            b.append(' ').append(flavour.trim());
        if (size != null && !size.isBlank())
            b.append(' ').append(size.trim());
        return b.toString();
    }

    /**
     * Ladha na maelezo a branch's huduma starts with (owner, 2026-12-04): what
     * Mipangilio already says, short - flavour, the first clause of the taste,
     * brand and aina - so nobody types it again at the branch.
     */
    public String shortDescription() {
        return shortDescription(flavour, taste, brand, drinkType);
    }

    public static String shortDescription(String flavour, String taste, String brand, String drinkType) {
        java.util.List<String> parts = new java.util.ArrayList<>();
        java.util.function.Consumer<String> add = v -> {
            if (v == null) return;
            String t = v.trim();
            if (t.isEmpty()) return;
            for (String p : parts)
                if (p.equalsIgnoreCase(t)) return;
            parts.add(t);
        };
        add.accept(flavour);
        if (taste != null && !taste.isBlank()) {
            String first = taste.trim().split("[;.\\n]")[0].trim();
            if (first.length() > 80) first = first.substring(0, 80).trim() + "…";
            add.accept(first);
        }
        add.accept(brand);
        add.accept(drinkType);
        String out = String.join(" · ", parts);
        if (out.length() > 250) out = out.substring(0, 249) + "…";
        return out.isEmpty() ? null : out;
    }
}
