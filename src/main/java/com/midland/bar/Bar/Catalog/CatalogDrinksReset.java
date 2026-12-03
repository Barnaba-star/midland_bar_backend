package com.midland.bar.Bar.Catalog;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Once (owner, 2026-12-04): the drinks typed into Mipangilio > Huduma by hand
 * go, for good, and the owner's 3,000-drink Excel (resources
 * catalog/drinks-3000.xlsx) comes in their place - see CatalogImportService.
 * Juisi, Chakula, Shisha, malighafi and mapishi are not touched; branches
 * keep what they sell. Runs after CatalogSetupSeed (the groups must exist)
 * and is marked done in app_once, so a restart never deletes again.
 */
@Slf4j
@Component
@Order(100)
@RequiredArgsConstructor
public class CatalogDrinksReset implements ApplicationRunner {

    static final String KEY = "catalog-drinks-reset-2026-12-04";

    private final JdbcTemplate jdbc;
    private final CatalogImportService importService;
    private final CatalogSetupSeed setupSeed;

    @Override
    public void run(ApplicationArguments args) {
        try {
            jdbc.execute("CREATE TABLE IF NOT EXISTS app_once (key VARCHAR(100) PRIMARY KEY, done_at TIMESTAMP NOT NULL DEFAULT NOW(), note VARCHAR(255))");
            Integer done = jdbc.queryForObject("SELECT COUNT(*) FROM app_once WHERE key = ?", Integer.class, KEY);
            if (done != null && done > 0)
                return;
            setupSeed.seed();
            int deleted = importService.deleteAllDrinks();
            CatalogImportService.Result r;
            try (var in = new ClassPathResource("catalog/drinks-3000.xlsx").getInputStream()) {
                r = importService.importXlsx(in, "system");
            }
            jdbc.update("INSERT INTO app_once (key, note) VALUES (?, ?)", KEY,
                    "deleted " + deleted + ", added " + r.added() + " of " + r.rows() + " rows");
            log.info("Drinks catalog replaced: {} old drinks deleted, {} added from the Excel ({} rows, {} skipped)",
                    deleted, r.added(), r.rows(), r.skipped());
        } catch (Exception e) {
            log.warn("Replacing the drinks catalog failed: {}", e.getMessage());
        }
    }
}
