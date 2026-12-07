package com.midland.bar.DataCare;

import com.midland.bar.Setting.Model.Branch;
import com.midland.bar.Setting.Repository.BranchRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.*;

/**
 * Utunzaji wa data (owner, 2026-12-07): how big the database is, what each
 * branch adds and costs, and the jobs that keep it small - archive what is
 * older than the live months, archive an unpaid branch, bring it back when
 * it pays.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DataCareService {

    private static final double GB = 1024d * 1024 * 1024;

    private final JdbcTemplate jdbc;
    private final DataCareSettingRepository settingRepository;
    private final ArchiveService archiveService;
    private final ArchiveBatchRepository batches;
    private final BranchRepository branchRepository;
    private final HousekeepingService housekeeping;
    private final FileStore files;

    public DataCareSetting settings() {
        return settingRepository.findById(1).orElseGet(DataCareSetting::new);
    }

    public DataCareSetting save(Map<String, Object> body) {
        DataCareSetting s = settings();
        if (body.get("liveMonths") instanceof Number n)
            s.setLiveMonths(Math.max(3, Math.min(60, n.intValue())));
        if (body.get("autoArchive") instanceof Boolean b)
            s.setAutoArchive(b);
        if (body.get("unpaidArchiveMonths") instanceof Number n)
            s.setUnpaidArchiveMonths(Math.max(0, Math.min(24, n.intValue())));
        if (body.get("usdPerGb") instanceof Number n)
            s.setUsdPerGb(Math.max(0, Math.min(10, n.doubleValue())));
        return settingRepository.save(s);
    }

    private long size(String table) {
        try {
            Long n = jdbc.queryForObject("SELECT pg_total_relation_size(to_regclass(?))", Long.class, table);
            return n == null ? 0 : n;
        } catch (Exception e) {
            return 0;
        }
    }

    /** The page's numbers: database, per branch, the estimate, the settings and the archive. */
    public Map<String, Object> usage() {
        DataCareSetting s = settings();
        long db = Optional.ofNullable(jdbc.queryForObject("SELECT pg_database_size(current_database())", Long.class)).orElse(0L);
        long billBytes = 0;
        for (String t : List.of("sales_opened", "bar_sales", "bar_reports", "service_store_report", "bill_payments", "staff_orders", "staff_order_lines"))
            billBytes += size(t);
        long billsAll = Optional.ofNullable(jdbc.queryForObject("SELECT COUNT(*) FROM sales_opened", Long.class)).orElse(0L);
        // A bill with its lines, reports and payments - measured on this database.
        long perBill = billsAll == 0 ? 6000 : Math.max(1000, billBytes / billsAll);

        Map<String, long[]> counts = new HashMap<>(); // all, last 30 days
        LocalDate d30 = LocalDate.now().minusDays(30);
        jdbc.query("SELECT branch_uid, COUNT(*), COUNT(*) FILTER (WHERE created_at >= ?) FROM sales_opened GROUP BY branch_uid",
                rs -> {
                    counts.put(rs.getString(1), new long[]{rs.getLong(2), rs.getLong(3)});
                }, d30);
        List<Map<String, Object>> branches = new ArrayList<>();
        long growth = 0;
        for (Branch b : branchRepository.findAll()) {
            if (Boolean.FALSE.equals(b.getIsActive()))
                continue;
            long[] c = counts.getOrDefault(b.getUid(), new long[2]);
            long bytes = c[0] * perBill, month = c[1] * perBill;
            growth += month;
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("uid", b.getUid());
            m.put("name", b.getBranchName());
            m.put("code", b.getBranchCode());
            m.put("blocked", b.isBlocked());
            m.put("paidUntil", b.getCloseSubscription());
            m.put("fee", b.getSubscriptionAmount());
            m.put("bills", c[0]);
            m.put("bills30", c[1]);
            m.put("bytes", bytes);
            m.put("bytesMonth", month);
            m.put("usdMonth", round(bytes / GB * s.getUsdPerGb()));
            m.put("archivedUnpaid", !batches.findUnpaidOpen(b.getUid()).isEmpty());
            branches.add(m);
        }
        branches.sort((a, b) -> Long.compare((long) b.get("bytes"), (long) a.get("bytes")));

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("dbBytes", db);
        out.put("perBillBytes", perBill);
        out.put("growthMonthBytes", growth);
        out.put("usdMonthNow", round(db / GB * s.getUsdPerGb()));
        // In a year, with no archive: today's size plus 12 months' growth.
        out.put("usdMonthInYear", round((db + growth * 12) / GB * s.getUsdPerGb()));
        // With the archive on: about liveMonths of growth stay live.
        out.put("usdMonthWithArchive", round((Math.min(db, growth * s.getLiveMonths()) + growth) / GB * s.getUsdPerGb()));
        out.put("filesWhere", files.where());
        out.put("filesRemote", files.remote());
        out.put("settings", s);
        out.put("housekeepingRules", housekeeping.rules());
        out.put("housekeepingLast", housekeeping.last());
        out.put("branches", branches);
        out.put("batches", batches.findAllNewestFirst().stream().limit(100).toList());
        return out;
    }

    private static double round(double v) {
        return Math.round(v * 100) / 100.0;
    }

    /** The day before which a branch's records go, by the live months. */
    public LocalDate oldCutoff() {
        return LocalDate.now().withDayOfMonth(1).minusMonths(settings().getLiveMonths());
    }

    // ------------------------------------------------------------ jobs

    /** 1st of each month, 03:00: every branch's records older than the live months - when ROOT turned it on. */
    @Scheduled(cron = "0 0 3 1 * *")
    public void monthly() {
        if (!Boolean.TRUE.equals(settings().getAutoArchive()))
            return;
        LocalDate cut = oldCutoff();
        for (Branch b : branchRepository.findAll()) {
            try {
                archiveService.archive(b.getUid(), cut, "OLD", "system");
            } catch (Exception e) {
                log.warn("Monthly archive of {} failed: {}", b.getBranchCode(), e.getMessage());
            }
        }
    }

    /**
     * Every night, 03:30: a branch unpaid for the set months has its history
     * archived (only with the automatic archive on); one that paid again gets
     * it back - that part always runs.
     */
    @Scheduled(cron = "0 30 3 * * *")
    public void unpaid() {
        DataCareSetting s = settings();
        LocalDate today = LocalDate.now();
        for (String uid : batches.branchesArchivedUnpaid()) {
            Branch b = branchRepository.findById(uid).orElse(null);
            if (b == null || !paid(b, today))
                continue;
            for (ArchiveBatch batch : batches.findUnpaidOpen(uid)) {
                try {
                    archiveService.restore(batch.getUid(), "system (amelipa)");
                } catch (Exception e) {
                    log.warn("Restore of {} for {} failed: {}", batch.getUid(), b.getBranchCode(), e.getMessage());
                }
            }
        }
        if (!Boolean.TRUE.equals(s.getAutoArchive()) || s.getUnpaidArchiveMonths() == null || s.getUnpaidArchiveMonths() <= 0)
            return;
        LocalDate limit = today.minusMonths(s.getUnpaidArchiveMonths());
        for (Branch b : branchRepository.findAll()) {
            if (b.getCloseSubscription() == null || !b.getCloseSubscription().isBefore(limit))
                continue;
            try {
                archiveService.archive(b.getUid(), today.plusDays(1), "UNPAID", "system");
            } catch (Exception e) {
                log.warn("Unpaid archive of {} failed: {}", b.getBranchCode(), e.getMessage());
            }
        }
    }

    static boolean paid(Branch b, LocalDate today) {
        return b.getCloseSubscription() != null && !b.getCloseSubscription().isBefore(today);
    }
}
