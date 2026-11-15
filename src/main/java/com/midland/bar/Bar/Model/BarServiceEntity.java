package com.midland.bar.Bar.Model;

import com.midland.bar.Utils.TenantEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.*;

@Entity
@AllArgsConstructor
@NoArgsConstructor
@Setter
@Getter
@ToString
@Table(name = "bar_services", indexes = {
        @Index(
                name = "idx_bar_services_branch",
                columnList = "branch_uid"
        ),
        @Index(
                name = "idx_bar_services_active",
                columnList = "is_active"
        )
})
public class BarServiceEntity extends TenantEntity {
    @Column(name = "service_name")
    private String serviceName;

    @Column(name = "service_code")
    private String serviceCode;

    /** The barcode / QR on the product (owner, 2026-11-12): scanned, it finds this at once - one per branch. */
    @Column(name = "barcode", length = 64)
    private String barcode;

    /** The barcode on its pack (crate / carton): scanned in the store it adds a whole pack (owner, 2026-11-12). */
    @Column(name = "pack_barcode", length = 64)
    private String packBarcode;

    /** The QR code on the product, beside its barcode - scanned, it finds this the same way (owner, 2026-11-14). */
    @Column(name = "qr_code", length = 255)
    private String qrCode;

    @Column(name = "description")
    private String description;

    /** Selling price of one unit. */
    @Column(name = "price")
    private Integer price;

    /*
     * A row here is a product on the bar's menu (a Castle Lite, a plate of
     * chips), not a salon service - the class and table keep their old names
     * so the sales and commission-split code that hangs off them is untouched.
     */

    /** DRINK, FOOD, SHISHA, POOL or JUICE - see ProductCategory. */
    @Column(name = "category")
    private String category;

    /** What one unit is - the thing sold one at a time: bottle, glass, plate... */
    @Column(name = "unit")
    private String unit;

    /**
     * What stock is bought in: crate, carton... Null when it is bought one
     * unit at a time. Stock is always counted in units; this is only how it
     * arrives and how the count is shown (5 crates + 23 bottles).
     */
    @Column(name = "pack_unit")
    private String packUnit;

    /** Units in one pack - 24 bottles to a crate. 1 when there is no pack. */
    @Column(name = "units_per_pack")
    private Integer unitsPerPack;

    /**
     * Cost of one pack (one unit when there is no pack), since that is what
     * the supplier's price is quoted in. Cost per unit = this / unitsPerPack.
     */
    @Column(name = "buying_price")
    private Integer buyingPrice;

    /**
     * Units on hand. Starts at 0 and only stock movements (Add Stock, sales)
     * change it - never the product form.
     */
    @Column(name = "stock_quantity")
    private Integer stockQuantity;

    /**
     * False for things made to order (most food), which are sold without a
     * count of units on hand.
     */
    @Column(name = "track_stock")
    private Boolean trackStock;


    /** SERVICE or STOCK_ITEM - see ServiceKind. Null on rows from before, which are services. */
    @Column(name = "kind")
    private String kind;

    /**
     * For a service made from a stock item (a mshikaki from beef): the stock
     * item it draws on. Null when the service is counted itself, or not at all.
     */
    @Column(name = "stock_source_uid")
    private String stockSourceUid;

    /** Units of the stock item one sale takes, in its smallest level: mshikaki 3, nusu 60. */
    @Column(name = "units_per_sale")
    private Integer unitsPerSale;

    /**
     * A stock item's ladder of measures, smallest first, as JSON:
     * [{"name":"Nyama","per":1,"base":1},{"name":"Mshikaki","per":3,"base":3},
     *  {"name":"Portion","per":10,"base":30},...]. "per" is how many of the
     * level below make one; "base" is how many of the smallest. Stock is
     * counted in the smallest level and bought in the largest.
     */
    @Column(name = "unit_ladder", columnDefinition = "TEXT")
    private String unitLadder;

    /**
     * The other stock items it is made from, beside stockSourceUid (rice
     * beside the fish of a wali samaki), as JSON - see Ingredients.
     */
    @Column(name = "extra_ingredients", columnDefinition = "TEXT")
    private String extraIngredients;

    /** For a service made from a stock item: which level of its ladder one sale is... */
    @Column(name = "sale_unit_name")
    private String saleUnitName;

    /** ...and how many of that level: 1 x Nusu, 2 x Mshikaki. */
    @Column(name = "sale_unit_count")
    private Integer saleUnitCount;

    @Column(name = "status")
    private String status;

    @Column(name = "usage_type")
    private String usageType;

    /**
     * The drink in the main office's catalog this product was taken from
     * (owner, 2026-11-14). Null for products the branch made itself.
     */
    @Column(name = "catalog_uid", length = 64)
    private String catalogUid;

    /**
     * Cut and counted (owner, 2026-11-14): true on a stock item that is bought
     * by weight (nyama, kilo) and cut by the cook into pieces that are then
     * counted - see StockCut. Its pieces are stock items with cutFromUid.
     */
    @Column(name = "cut_source")
    private Boolean cutSource;

    /** For a piece (Mshikaki, Portion, Pande): the stock item it is cut from. */
    @Column(name = "cut_from_uid", length = 64)
    private String cutFromUid;

    /**
     * Pieces usually got from one buying unit of the source (one kilo), as a
     * range - only to point out a cut far from it, never to count stock.
     */
    @Column(name = "cut_min")
    private Integer cutMin;

    @Column(name = "cut_max")
    private Integer cutMax;

    /**
     * Teach-by-photo (owner, 2026-11-15): the words the phone read off this
     * product's label in the photos it was shown ("castle", "lite", "375ml"),
     * space-separated. A new photo is matched against these - only to suggest,
     * the person still taps the right one.
     */
    @Column(name = "photo_words", length = 1000)
    private String photoWords;

    /** The label's colour mix from those photos (hue bins, 0-99 each, comma-separated). */
    @Column(name = "photo_color", length = 200)
    private String photoColor;

}
