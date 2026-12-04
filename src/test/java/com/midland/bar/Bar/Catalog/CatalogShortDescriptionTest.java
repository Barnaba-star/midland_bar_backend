package com.midland.bar.Bar.Catalog;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CatalogShortDescriptionTest {

    @Test
    void takesFlavourFirstTasteClauseBrandAndType() {
        assertEquals("Ladha hutegemea variant · Coca-Cola · Soft Drink",
                CatalogItem.shortDescription(null, "Ladha hutegemea variant; thibitisha maelezo ya mtengenezaji.", "Coca-Cola", "Soft Drink"));
        assertEquals("Lime · Tamu, ndimu · 7UP",
                CatalogItem.shortDescription("Lime", "Tamu, ndimu. Gesi nyingi", "7UP", " "));
    }

    @Test
    void nothingGivesNull() {
        assertNull(CatalogItem.shortDescription(null, "  ", "", null));
    }
}
