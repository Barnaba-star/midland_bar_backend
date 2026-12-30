package com.midland.bar.DataCare;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.*;

/**
 * Throws away what is only useful for a while (owner, 2026-12-07): customers'
 * calls and orders from tables, notices, SMS records, phones' replay records,
 * old push tokens, quiz answers, store movements. Business records - sales,
 * money, stock, commission - are never touched here; they go to the archive.
 * Every night at 02:15, and from the Hifadhi page.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class HousekeepingService {

    /** {table, time column, days kept, extra condition or null}. */
    static final List<Object[]> RULES = List.of(
            new Object[]{"table_calls", "called_at", 30, null},
            new Object[]{"table_orders", "placed_at", 90, null},
            new Object[]{"customer_feedback", "sent_at", 180, null},
            new Object[]{"notifications", "notified_at", 90, null},
            new Object[]{"sms_logs", "sent_at", 180, null},
            new Object[]{"offline_ops", "applied_at", 30, null},
            new Object[]{"bar_push_tokens", "updated_at", 60, null},
            new Object[]{"bar_quiz_answers", "answered_at", 30, null},
            new Object[]{"store_location_moves", "moved_at", 400, null},
            // Jicho counts people every 5 minutes; cases (module ulinzi) stay with their pictures.
            new Object[]{"bar_jicho_events", "created_at", 60, "module = 'watu'"},
            new Object[]{"bar_jicho_pair_codes", "expires_at", 1, null}
    );

    private final JdbcTemplate jdbc;

    /** What the last run did: when, and rows per table. */
    private volatile Map<String, Object> last = Map.of();

    public Map<String, Object> last() {
        return last;
    }

    public List<Map<String, Object>> rules() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Object[] r : RULES)
            out.add(Map.of("table", r[0], "days", r[2]));
        return out;
    }

    @Scheduled(cron = "0 15 2 * * *")
    public void nightly() {
        run();
    }

    /** Each table on its own: one that fails (or is missing) does not stop the rest. */
    public Map<String, Object> run() {
        Set<String> cols = new HashSet<>(jdbc.queryForList(
                "SELECT table_name || '.' || column_name FROM information_schema.columns WHERE table_schema = current_schema()", String.class));
        Map<String, Integer> rows = new LinkedHashMap<>();
        LocalDateTime now = LocalDateTime.now();
        for (Object[] r : RULES) {
            String table = (String) r[0], col = (String) r[1];
            if (!cols.contains(table + "." + col))
                continue;
            try {
                int n = jdbc.update("DELETE FROM " + table + " WHERE " + col + " < ?" + (r[3] == null ? "" : " AND " + r[3]),
                        now.minusDays((Integer) r[2]));
                if (n > 0)
                    rows.put(table, n);
            } catch (Exception e) {
                log.warn("Housekeeping {} skipped: {}", table, e.getMessage());
            }
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("at", now.toString());
        out.put("rows", rows);
        last = out;
        if (!rows.isEmpty())
            log.info("Housekeeping removed {}", rows);
        return out;
    }
}
