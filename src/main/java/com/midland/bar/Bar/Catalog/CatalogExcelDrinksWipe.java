package com.midland.bar.Bar.Catalog;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Once (owner, 2026-12-05): every drink and juice that came into Mipangilio >
 * Huduma from the Excel files (the 3,000 and 10,000 ones, created_by 'system',
 * and any "Pakia Excel" upload, created_by an email) leaves the database for
 * good. Hand-typed huduma (created_by a user uid), food, shisha, malighafi and
 * mapishi stay, and so does a juice a Malighafi piece points at. Branches keep
 * the huduma they already sell; those only stop pointing at the catalog.
 * Runs after the imports (Order 100/101) so they never come back; marked done
 * in app_once.
 */
@Slf4j
@Component
@Order(105)
@RequiredArgsConstructor
public class CatalogExcelDrinksWipe implements ApplicationRunner {

    static final String KEY = "catalog-excel-drinks-wipe-2026-12-05";

    static final String DOOMED = """
            SELECT c.uid FROM drink_catalog c
            WHERE c.category IN ('DRINK', 'JUICE')
              AND (c.created_by = 'system' OR c.created_by LIKE '%@%')
              AND NOT EXISTS (SELECT 1 FROM drink_catalog k
                              WHERE k.cut_pieces IS NOT NULL AND k.cut_pieces LIKE '%' || c.uid || '%')
            """;

    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;

    @Override
    public void run(ApplicationArguments args) {
        try {
            jdbc.execute("CREATE TABLE IF NOT EXISTS app_once (key VARCHAR(100) PRIMARY KEY, done_at TIMESTAMP NOT NULL DEFAULT NOW(), note VARCHAR(255))");
            Integer done = jdbc.queryForObject("SELECT COUNT(*) FROM app_once WHERE key = ?", Integer.class, KEY);
            if (done != null && done > 0)
                return;
            int[] n = tx.execute(s -> {
                jdbc.execute("CREATE TEMP TABLE IF NOT EXISTS wipe_uids (uid VARCHAR(64) PRIMARY KEY) ON COMMIT DROP");
                jdbc.update("INSERT INTO wipe_uids (uid) " + DOOMED);
                int unlinked = jdbc.update("UPDATE bar_services SET catalog_uid = NULL WHERE catalog_uid IN (SELECT uid FROM wipe_uids)");
                int deleted = jdbc.update("DELETE FROM drink_catalog WHERE uid IN (SELECT uid FROM wipe_uids)");
                jdbc.update("INSERT INTO app_once (key, note) VALUES (?, ?)", KEY,
                        "deleted " + deleted + ", branch huduma unlinked " + unlinked);
                return new int[]{deleted, unlinked};
            });
            log.info("Excel drinks wiped from the catalog: {} deleted, {} branch huduma unlinked", n[0], n[1]);
        } catch (Exception e) {
            log.warn("Wiping the Excel drinks failed: {}", e.getMessage());
        }
    }
}
