package com.midland.bar.DataCare;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.midland.bar.Setting.Model.Branch;
import com.midland.bar.Setting.Repository.BranchRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * Moves a branch's old day-to-day records out of the live database
 * (owner, 2026-12-07): sales and their lines, staff orders, stock
 * movements, closed shifts, decided spend requests - dated before a cutoff.
 * <p>
 * Every row is first written to a compressed file (the FileStore: S3 when
 * set, else the server's disk) and counted; the day, item and staff totals
 * are kept live; only then, in one transaction, are the rows deleted - and
 * if the counts do not match what was written, nothing is deleted. A batch
 * can be put back whole (restore).
 * <p>
 * Money still running is never touched: unpaid bills, income and expense
 * pots, cash-ups, commission, debts, suppliers and purchases stay live.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ArchiveService {

    /** {table, extra condition} - picked by branch and date; their linked rows follow. */
    static final List<String[]> SEEDS = List.of(
            new String[]{"sales_opened", "COALESCE(payment_status, '') <> 'PENDING'"},
            new String[]{"staff_orders", null},
            new String[]{"stock_adjustments", null},
            new String[]{"stock_takes", null},
            new String[]{"stock_receipts", null},
            new String[]{"stock_cuts", null},
            new String[]{"work_shifts", "closed_at IS NOT NULL"},
            new String[]{"spend_requests", "COALESCE(status, '') <> 'PENDING'"}
    );

    /** Links the database does not declare: {child, column, parent, parent column}. */
    static final List<String[]> LINKS = List.of(
            new String[]{"bill_transfers", "bill_uid", "sales_opened", "uid"},
            new String[]{"bill_refunds", "bill_uid", "sales_opened", "uid"},
            new String[]{"bill_discounts", "bill_uid", "sales_opened", "uid"},
            new String[]{"offer_uses", "bill_uid", "sales_opened", "uid"},
            new String[]{"bill_line_voids", "sales_opened_uid", "sales_opened", "uid"}
    );

    /** Never archived, whatever links to them. */
    static final Set<String> NEVER = Set.of("income_expenses", "income_expenses_description", "cash_ups", "cash_up_lines",
            "staff_commissions", "staff_losses", "debt_entries", "debt_customers", "supplier_entries", "purchase_orders",
            "purchase_order_lines", "stock_and_purchase", "stock_and_purchase_descriptions", "subscription_payments",
            "bar_services", "bar_staffs", "branches", "users", "archive_batches", "archive_day_totals");

    private static final ObjectMapper JSON = new ObjectMapper();

    private final NamedParameterJdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final FileStore files;
    private final ArchiveBatchRepository batches;
    private final BranchRepository branchRepository;

    // ------------------------------------------------------------ what goes

    /** One table's part of the batch: its rule (SQL) and position. */
    record Part(String table, String where) {}

    /** The tables and rules, parents first (restore order); deleting runs it backwards. */
    List<Part> plan() {
        Set<String> cols = new HashSet<>(jdbc.getJdbcTemplate().queryForList(
                "SELECT table_name || '.' || column_name FROM information_schema.columns WHERE table_schema = current_schema()", String.class));
        Map<String, String> rule = new LinkedHashMap<>();
        for (String[] s : SEEDS) {
            if (!cols.contains(s[0] + ".branch_uid") || !cols.contains(s[0] + ".created_at"))
                continue;
            rule.put(s[0], "(branch_uid = :branch AND created_at < :cut" + (s[1] == null ? "" : " AND " + s[1]) + ")");
        }
        // Declared foreign keys plus our own links: child -> parent.
        List<String[]> links = new ArrayList<>(jdbc.getJdbcTemplate().query("""
                SELECT kcu.table_name, kcu.column_name, ccu.table_name, ccu.column_name
                FROM information_schema.table_constraints tc
                JOIN information_schema.key_column_usage kcu ON tc.constraint_name = kcu.constraint_name AND tc.table_schema = kcu.table_schema
                JOIN information_schema.constraint_column_usage ccu ON ccu.constraint_name = tc.constraint_name AND ccu.table_schema = tc.table_schema
                WHERE tc.constraint_type = 'FOREIGN KEY' AND tc.table_schema = current_schema()
                """, (rs, i) -> new String[]{rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4)}));
        for (String[] l : LINKS)
            if (cols.contains(l[0] + "." + l[1]))
                links.add(l);
        // Parent order: a table comes after every parent it is reached from.
        List<String> order = new ArrayList<>(rule.keySet());
        Set<String> used = new HashSet<>();
        boolean grew = true;
        while (grew) {
            grew = false;
            for (String[] l : links) {
                String child = l[0], parent = l[2];
                String key = String.join(".", l);
                if (!rule.containsKey(parent) || used.contains(key) || NEVER.contains(child) || child.equals(parent))
                    continue;
                used.add(key);
                String via = l[1] + " IN (SELECT " + l[3] + " FROM " + parent + " WHERE " + rule.get(parent) + ")";
                rule.merge(child, "(" + via + ")", (a, b) -> "(" + a + " OR " + b + ")");
                order.remove(child);
                order.add(child);
                grew = true;
            }
        }
        List<Part> out = new ArrayList<>();
        for (String t : order)
            out.add(new Part(t, rule.get(t)));
        return out;
    }

    private MapSqlParameterSource params(String branch, LocalDate cut) {
        return new MapSqlParameterSource().addValue("branch", branch).addValue("cut", cut);
    }

    /** Rows per table that a cutoff would take - nothing is touched. */
    public Map<String, Long> count(String branch, LocalDate cut) {
        Map<String, Long> out = new LinkedHashMap<>();
        for (Part p : plan()) {
            Long n = jdbc.queryForObject("SELECT COUNT(*) FROM " + p.table() + " WHERE " + p.where(), params(branch, cut), Long.class);
            if (n != null && n > 0)
                out.put(p.table(), n);
        }
        return out;
    }

    // ------------------------------------------------------------ archive

    /**
     * Archives one branch's records dated before {@code cut}. Returns the
     * batch, or null when there was nothing to take.
     */
    public ArchiveBatch archive(String branchUid, LocalDate cut, String reason, String by) throws IOException {
        Branch branch = branchRepository.findById(branchUid).orElseThrow(() -> new IllegalArgumentException("BRANCH_NOT_FOUND"));
        List<Part> plan = plan();
        MapSqlParameterSource p = params(branchUid, cut);
        Map<String, Long> want = count(branchUid, cut);
        if (want.isEmpty())
            return null;

        String uid = UUID.randomUUID().toString();
        String name = "archive/" + branchUid + "/" + cut + "-" + uid.substring(0, 8) + ".jsonl.gz";
        Path tmp = Files.createTempFile("archive-", ".jsonl.gz");
        Map<String, Long> written = new LinkedHashMap<>();
        try {
            // 1. Every row, parents first, into the file.
            try (Writer w = new OutputStreamWriter(new GZIPOutputStream(new BufferedOutputStream(Files.newOutputStream(tmp))), StandardCharsets.UTF_8)) {
                for (Part part : plan) {
                    long[] n = {0};
                    jdbc.query("SELECT row_to_json(x)::text FROM " + part.table() + " x WHERE " + part.where(), p, rs -> {
                        try {
                            w.write("{\"t\":\"" + part.table() + "\",\"r\":" + rs.getString(1) + "}\n");
                        } catch (IOException e) {
                            throw new UncheckedIOException(e);
                        }
                        n[0]++;
                    });
                    if (n[0] > 0)
                        written.put(part.table(), n[0]);
                }
            }
            if (!written.equals(want))
                throw new IllegalStateException("ARCHIVE_COUNT_CHANGED " + want + " vs " + written);
            // 2. The file is safe before anything is deleted.
            files.put(name, tmp, "application/gzip");
            long bytes = Files.size(tmp);

            // 3. Totals kept, rows deleted - all or nothing.
            ArchiveBatch b = new ArchiveBatch();
            tx.executeWithoutResult(s -> {
                keepTotals(uid, p);
                LocalDate[] range = range(p);
                List<Part> back = new ArrayList<>(plan);
                Collections.reverse(back);
                Map<String, Long> deleted = new LinkedHashMap<>();
                for (Part part : back) {
                    int n = jdbc.update("DELETE FROM " + part.table() + " WHERE " + part.where(), p);
                    if (n > 0)
                        deleted.put(part.table(), (long) n);
                }
                if (!deleted.equals(written))
                    throw new IllegalStateException("ARCHIVE_DELETE_MISMATCH " + written + " vs " + deleted);
                b.setUid(uid);
                b.setBranchUid(branchUid);
                b.setBranchName(branch.getBranchName());
                b.setReason(reason);
                b.setCutoff(cut);
                b.setFromDay(range[0]);
                b.setToDay(range[1]);
                b.setFile(name);
                b.setFileBytes(bytes);
                b.setRows(written.values().stream().mapToLong(Long::longValue).sum());
                b.setBills(written.getOrDefault("sales_opened", 0L));
                b.setTablesJson(json(written));
                b.setCreatedAt(LocalDateTime.now());
                b.setCreatedBy(by);
                batches.save(b);
            });
            log.info("Archived {} rows of branch {} before {} ({}) to {}", b.getRows(), branch.getBranchCode(), cut, reason, name);
            return b;
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    /** The first and last day of the bills going (null when only other records go). */
    private LocalDate[] range(MapSqlParameterSource p) {
        Map<String, Object> r = jdbc.queryForMap(
                "SELECT MIN(created_at) AS a, MAX(created_at) AS b FROM sales_opened WHERE branch_uid = :branch AND created_at < :cut AND COALESCE(payment_status, '') <> 'PENDING'", p);
        return new LocalDate[]{toDay(r.get("a")), toDay(r.get("b"))};
    }

    private static LocalDate toDay(Object o) {
        if (o instanceof java.sql.Date d) return d.toLocalDate();
        if (o instanceof java.sql.Timestamp t) return t.toLocalDateTime().toLocalDate();
        return null;
    }

    private static final String BILLS = "SELECT uid FROM sales_opened WHERE branch_uid = :branch AND created_at < :cut AND COALESCE(payment_status, '') <> 'PENDING'";

    /** Day, item and staff totals of the bills going, kept live under the batch. */
    private void keepTotals(String batch, MapSqlParameterSource p) {
        MapSqlParameterSource q = new MapSqlParameterSource(p.getValues()).addValue("batch", batch);
        jdbc.update("""
                INSERT INTO archive_day_totals (uid, batch_uid, branch_uid, day, kind, ref_uid, name, quantity, amount, cost, staff_amount, bills)
                SELECT gen_random_uuid()::text, :batch, :branch, o.created_at, 'DAY', NULL, NULL, NULL,
                       SUM(COALESCE(o.paid_amount, o.bill, 0)), NULL, NULL, COUNT(*)
                FROM sales_opened o WHERE o.uid IN (""" + BILLS + ") GROUP BY o.created_at", q);
        jdbc.update("""
                INSERT INTO archive_day_totals (uid, batch_uid, branch_uid, day, kind, ref_uid, name, quantity, amount, cost, staff_amount, bills)
                SELECT gen_random_uuid()::text, :batch, :branch, s.created_at, 'ITEM', s.bar_service_uid, MAX(v.service_name),
                       SUM(COALESCE(s.quantity, 0)), SUM(COALESCE(s.line_total, 0)), SUM(COALESCE(s.line_cost, 0)), NULL, COUNT(DISTINCT s.sales_opened)
                FROM bar_sales s LEFT JOIN bar_services v ON v.uid = s.bar_service_uid
                WHERE s.sales_opened IN (""" + BILLS + ") AND COALESCE(s.is_active, true) GROUP BY s.created_at, s.bar_service_uid", q);
        jdbc.update("""
                INSERT INTO archive_day_totals (uid, batch_uid, branch_uid, day, kind, ref_uid, name, quantity, amount, cost, staff_amount, bills)
                SELECT gen_random_uuid()::text, :batch, :branch, r.created_at, 'STAFF', r.bar_staff_uid,
                       MAX(TRIM(COALESCE(st.first_name, '') || ' ' || COALESCE(st.last_name, ''))),
                       SUM(COALESCE(s.quantity, 0)), SUM(COALESCE(s.line_total, 0)), NULL, SUM(COALESCE(r.staff_amount, 0)), COUNT(DISTINCT s.sales_opened)
                FROM bar_reports r JOIN bar_sales s ON s.uid = r.bar_sales LEFT JOIN bar_staffs st ON st.uid = r.bar_staff_uid
                WHERE s.sales_opened IN (""" + BILLS + ") AND r.bar_staff_uid IS NOT NULL AND COALESCE(r.is_active, true)"
                + " GROUP BY r.created_at, r.bar_staff_uid", q);
    }

    private static String json(Object o) {
        try {
            return JSON.writeValueAsString(o);
        } catch (Exception e) {
            return String.valueOf(o);
        }
    }

    // ------------------------------------------------------------ restore

    /** Puts a batch back, row by row in the file's order (parents first); its totals go. */
    public long restore(String batchUid, String by) throws IOException {
        ArchiveBatch b = batches.findById(batchUid).orElseThrow(() -> new IllegalArgumentException("BATCH_NOT_FOUND"));
        if (b.getRestoredAt() != null)
            throw new IllegalStateException("ALREADY_RESTORED");
        long[] n = {0};
        try (InputStream raw = files.open(b.getFile())) {
            if (raw == null)
                throw new IllegalStateException("FILE_MISSING");
            try (BufferedReader r = new BufferedReader(new InputStreamReader(new GZIPInputStream(raw), StandardCharsets.UTF_8))) {
                tx.executeWithoutResult(s -> {
                    try {
                        String line;
                        while ((line = r.readLine()) != null) {
                            if (line.isBlank()) continue;
                            var node = JSON.readTree(line);
                            String table = node.get("t").asText();
                            if (!table.matches("[a-z_]+"))
                                throw new IllegalStateException("BAD_TABLE " + table);
                            n[0] += jdbc.update("INSERT INTO " + table + " SELECT * FROM json_populate_record(NULL::" + table
                                            + ", CAST(:row AS json)) ON CONFLICT DO NOTHING",
                                    new MapSqlParameterSource("row", node.get("r").toString()));
                        }
                    } catch (IOException e) {
                        throw new UncheckedIOException(e);
                    }
                    jdbc.update("DELETE FROM archive_day_totals WHERE batch_uid = :b", new MapSqlParameterSource("b", batchUid));
                    b.setRestoredAt(LocalDateTime.now());
                    b.setRestoredBy(by);
                    batches.save(b);
                });
            }
        }
        log.info("Restored archive batch {} of branch {}: {} rows", batchUid, b.getBranchName(), n[0]);
        return n[0];
    }

    // ------------------------------------------------------------ old totals

    /** Archived months of a branch: per month bills and money, the top items and staff. */
    public Map<String, Object> oldTotals(String branchUid, LocalDate from, LocalDate to) {
        MapSqlParameterSource p = new MapSqlParameterSource().addValue("b", branchUid).addValue("f", from).addValue("t", to);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("months", jdbc.queryForList("""
                SELECT to_char(day, 'YYYY-MM') AS month, SUM(bills) AS bills, SUM(amount) AS amount
                FROM archive_day_totals WHERE branch_uid = :b AND kind = 'DAY' AND day BETWEEN :f AND :t
                GROUP BY 1 ORDER BY 1""", p));
        out.put("items", jdbc.queryForList("""
                SELECT MAX(name) AS name, SUM(quantity) AS quantity, SUM(amount) AS amount, SUM(cost) AS cost
                FROM archive_day_totals WHERE branch_uid = :b AND kind = 'ITEM' AND day BETWEEN :f AND :t
                GROUP BY ref_uid ORDER BY SUM(amount) DESC LIMIT 30""", p));
        out.put("staff", jdbc.queryForList("""
                SELECT MAX(name) AS name, SUM(amount) AS amount, SUM(staff_amount) AS commission, SUM(bills) AS bills
                FROM archive_day_totals WHERE branch_uid = :b AND kind = 'STAFF' AND day BETWEEN :f AND :t
                GROUP BY ref_uid ORDER BY SUM(amount) DESC LIMIT 50""", p));
        return out;
    }
}
