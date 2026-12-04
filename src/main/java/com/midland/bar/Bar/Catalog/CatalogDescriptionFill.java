package com.midland.bar.Bar.Catalog;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Once (owner, 2026-12-04): a branch's huduma taken from Mipangilio with an
 * empty "Ladha na maelezo" gets the short one from its catalog item
 * (CatalogItem.shortDescription) - what is already typed is never touched.
 * Marked done in app_once, so it runs a single time.
 */
@Slf4j
@Component
@Order(110)
@RequiredArgsConstructor
public class CatalogDescriptionFill implements ApplicationRunner {

    static final String KEY = "catalog-description-fill-2026-12-04";

    private final JdbcTemplate jdbc;

    @Override
    public void run(ApplicationArguments args) {
        try {
            jdbc.execute("CREATE TABLE IF NOT EXISTS app_once (key VARCHAR(100) PRIMARY KEY, done_at TIMESTAMP NOT NULL DEFAULT NOW(), note VARCHAR(255))");
            Integer done = jdbc.queryForObject("SELECT COUNT(*) FROM app_once WHERE key = ?", Integer.class, KEY);
            if (done != null && done > 0)
                return;
            int[] filled = {0};
            jdbc.query("""
                    SELECT s.uid, c.flavour, c.taste, c.brand, c.drink_type
                    FROM bar_services s JOIN drink_catalog c ON c.uid = s.catalog_uid
                    WHERE s.description IS NULL OR TRIM(s.description) = ''
                    """, rs -> {
                String text = CatalogItem.shortDescription(rs.getString("flavour"), rs.getString("taste"),
                        rs.getString("brand"), rs.getString("drink_type"));
                if (text != null)
                    filled[0] += jdbc.update("UPDATE bar_services SET description = ? WHERE uid = ?", text, rs.getString("uid"));
            });
            jdbc.update("INSERT INTO app_once (key, note) VALUES (?, ?)", KEY, "filled " + filled[0]);
            log.info("Huduma descriptions filled from the catalog: {}", filled[0]);
        } catch (Exception e) {
            log.warn("Filling huduma descriptions failed: {}", e.getMessage());
        }
    }
}
