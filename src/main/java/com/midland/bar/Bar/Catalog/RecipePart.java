package com.midland.bar.Bar.Catalog;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * One kipimo a dish of the catalog takes per sale (owner, 2026-11-15):
 * "Mshikaki 3 x Mshikaki (Nyama ya ng'ombe)", "Wali 1 x Sahani".
 * [unit] is a measure of the kipimo's ladder, or for one that is cut, one of
 * its pieces (or Gramu / Kilo of the raw meat).
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class RecipePart {
    /** The KIPIMO in the catalog. */
    private String kipimoUid;
    private String unit;
    private Integer count;
}
