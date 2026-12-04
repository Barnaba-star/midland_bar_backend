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
 * Once (owner, 2026-12-04): the owner's 10,000-row drinks Excel
 * (resources catalog/drinks-10000.xlsx, Size_Label names) is added to
 * Mipangilio > Huduma - only the drinks not there yet; a drink already in the
 * catalog (same drink and volume, whatever its size word, or same barcode) is
 * skipped. Runs after CatalogDrinksReset; marked done in app_once.
 */
@Slf4j
@Component
@Order(101)
@RequiredArgsConstructor
public class CatalogDrinks10kImport implements ApplicationRunner {

    static final String KEY = "catalog-drinks-import-10000-2026-12-04";

    private final JdbcTemplate jdbc;
    private final CatalogImportService importService;

    @Override
    public void run(ApplicationArguments args) {
        try {
            jdbc.execute("CREATE TABLE IF NOT EXISTS app_once (key VARCHAR(100) PRIMARY KEY, done_at TIMESTAMP NOT NULL DEFAULT NOW(), note VARCHAR(255))");
            Integer done = jdbc.queryForObject("SELECT COUNT(*) FROM app_once WHERE key = ?", Integer.class, KEY);
            if (done != null && done > 0)
                return;
            CatalogImportService.Result r;
            try (var in = new ClassPathResource("catalog/drinks-10000.xlsx").getInputStream()) {
                r = importService.importXlsx(in, "system");
            }
            jdbc.update("INSERT INTO app_once (key, note) VALUES (?, ?)", KEY,
                    "added " + r.added() + ", skipped " + r.skipped() + " of " + r.rows() + " rows");
            log.info("Drinks Excel 10,000 imported: {} added, {} already there ({} rows)", r.added(), r.skipped(), r.rows());
        } catch (Exception e) {
            log.warn("Importing the 10,000 drinks Excel failed: {}", e.getMessage());
        }
    }
}
