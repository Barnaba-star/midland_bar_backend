package com.midland.bar.Bar;

import com.midland.bar.Bar.Catalog.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Owner, 2026-12-04: the hand-typed drinks are replaced once by the 3,000-drink
 * Excel; names follow Kubwa / Kati / Ndogo; uploading the same Excel again adds nothing.
 */
@SpringBootTest
@org.junit.jupiter.api.Tag("local")
class CatalogImportTest {

    @Autowired JdbcTemplate jdbc;
    @Autowired CatalogImportService importService;
    @Autowired CatalogDrinksReset reset;
    @Autowired CatalogDrinks10kImport tenK;

    /** Kubwa / Kati / Ndogo of one drink, as shown: name + volume. */
    private List<String> names(String prefix) {
        return jdbc.queryForList("SELECT name || ' ' || COALESCE(size,'') FROM drink_catalog WHERE name ~* ? ORDER BY name", String.class,
                "^" + prefix.replace("%", "").trim() + " (Kubwa|Kati|Ndogo)( [0-9]+)?$");
    }

    @Test
    void replacedOnceWithTheExcel() throws Exception {
        // Run the one-time job afresh on this local DB (its earlier run may predate a fix).
        jdbc.update("DELETE FROM drink_catalog WHERE created_by = 'system'");
        jdbc.update("DELETE FROM app_once WHERE key IN ('catalog-drinks-reset-2026-12-04', 'catalog-drinks-import-10000-2026-12-04')");
        reset.run(null);
        reset.run(null); // the second start-up does nothing
        tenK.run(null);
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM app_once WHERE key = 'catalog-drinks-reset-2026-12-04'", Integer.class));
        Map<String, Object> counts = jdbc.queryForMap("SELECT SUM(CASE WHEN category='DRINK' THEN 1 ELSE 0 END) d, SUM(CASE WHEN category='JUICE' THEN 1 ELSE 0 END) j FROM drink_catalog");
        System.out.println("CATALOG COUNTS " + counts + " note=" + jdbc.queryForObject("SELECT note FROM app_once WHERE key = 'catalog-drinks-reset-2026-12-04'", String.class));
        assertTrue(((Number) counts.get("d")).intValue() > 1500);

        System.out.println("SAFARI " + names("Safari Lager%"));
        System.out.println("COKE " + names("Coca-Cola Original%"));
        System.out.println("KONYAGI " + names("Konyagi Original%"));
        assertTrue(names("Safari Lager %").containsAll(List.of("Safari Lager Kubwa 500ml", "Safari Lager Ndogo 330ml")));
        assertTrue(names("Coca-Cola Original %").contains("Coca-Cola Original Kati 1L"));
        Map<String, Object> safari = jdbc.queryForMap("SELECT brand, drink_type, pack_unit, units_per_pack, unit, taste FROM drink_catalog WHERE name = 'Safari Lager Kubwa'");
        System.out.println("SAFARI ROW " + safari);
        assertEquals("Kreti", safari.get("pack_unit"));
        assertEquals(24, ((Number) safari.get("units_per_pack")).intValue());
        assertEquals("Beer", safari.get("drink_type"));

        // The 10,000 Excel (Size_Label names) came in after: no drink twice.
        System.out.println("10K NOTE " + jdbc.queryForObject("SELECT note FROM app_once WHERE key = 'catalog-drinks-import-10000-2026-12-04'", String.class));
        System.out.println("SAFARI ALL " + jdbc.queryForList("SELECT name || ' ' || COALESCE(size,'') FROM drink_catalog WHERE name ILIKE 'Safari Lager%' ORDER BY name", String.class));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM drink_catalog WHERE name ~* '^Safari Lager (Kubwa|Kati|Ndogo)$' AND size = '500ml'", Integer.class));

        try (var in = new ClassPathResource("catalog/drinks-3000.xlsx").getInputStream()) {
            CatalogImportService.Result again = importService.importXlsx(in, "test");
            assertEquals(0, again.added());
        }
    }
}
