package com.midland.bar.Bar.MyCommission;

import com.midland.bar.Bar.Model.BarStaff;
import com.midland.bar.Bar.Repository.BarStaffRepository;
import com.midland.bar.Config.Security.LoggerUser;
import com.midland.bar.Config.Security.StaffSession;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.*;

/**
 * A waiter's own commission at Staff Sell (owner, 2026-11-11): today, this
 * week, this month and the last 14 days - earned (bonuses included), paid,
 * shortages and what is still owed to them.
 *
 * Signed in with code + PIN: always their own (staffUid is ignored). At a
 * till opened by a manager (keypad): the staff whose code was typed, sent as
 * staffUid, in this branch only.
 */
@RestController
@RequestMapping("/bar/staffSell")
@RequiredArgsConstructor
public class MyCommissionController {

    private static final int DAYS = 14;

    private final EntityManager em;
    private final BarStaffRepository barStaffRepository;
    private final com.midland.bar.Bar.Table.TableCallRepository callRepository;

    @PreAuthorize("@authChecker.hasPermissionOrRoot('VIEW_SALES')")
    @GetMapping("/myCommission")
    public ResponseEntity<?> myCommission(@RequestParam(required = false) String staffUid) {
        String branch = LoggerUser.getBranchUIDOrMain();
        String who = StaffSession.active() ? StaffSession.staffUid() : staffUid;
        if (who == null || who.isBlank())
            return ResponseEntity.badRequest().body(Map.of("message", "Chagua mhudumu"));
        Optional<BarStaff> staff = barStaffRepository.findBarStaffByUID(who, branch);
        if (staff.isEmpty())
            return ResponseEntity.status(404).body(Map.of("message", "Mhudumu hapatikani"));

        LocalDate today = LocalDate.now();
        LocalDate weekStart = today.with(DayOfWeek.MONDAY);
        LocalDate monthStart = today.withDayOfMonth(1);
        // Last month and this year too (owner, 2026-11-12).
        LocalDate lastMonthStart = monthStart.minusMonths(1);
        LocalDate yearStart = today.withDayOfYear(1);
        LocalDate from = yearStart.isBefore(lastMonthStart) ? yearStart : lastMonthStart;
        if (today.minusDays(DAYS - 1).isBefore(from))
            from = today.minusDays(DAYS - 1);

        List<Object[]> rows = em.createQuery("""
                SELECT s.createdAt, COALESCE(s.totalAmount, 0), COALESCE(s.payedAmount, 0), COALESCE(s.lossAmount, 0),
                       COALESCE(s.bonusAmount, 0), COALESCE(s.remainingAmount, 0)
                FROM StaffCommissions s
                WHERE s.barStaff.uid = :staff AND s.branchUid = :branch AND s.isActive = true AND s.createdAt >= :from
                ORDER BY s.createdAt DESC
                """, Object[].class)
                .setParameter("staff", who).setParameter("branch", branch).setParameter("from", from)
                .getResultList();

        long[] tday = new long[5], week = new long[5], month = new long[5], lastMonth = new long[5], year = new long[5];
        List<Map<String, Object>> days = new ArrayList<>();
        for (Object[] r : rows) {
            LocalDate d = (LocalDate) r[0];
            long[] v = {num(r[1]), num(r[2]), num(r[3]), num(r[4]), num(r[5])};
            if (d.equals(today)) add(tday, v);
            if (!d.isBefore(weekStart)) add(week, v);
            if (!d.isBefore(monthStart)) add(month, v);
            if (!d.isBefore(lastMonthStart) && d.isBefore(monthStart)) add(lastMonth, v);
            if (!d.isBefore(yearStart)) add(year, v);
            if (!d.isBefore(today.minusDays(DAYS - 1))) {
                Map<String, Object> m = sums(v);
                m.put("date", d.toString());
                days.add(m);
            }
        }
        // Still owed from before this month too - what they will be paid.
        Number owedAll = em.createQuery("""
                SELECT COALESCE(SUM(s.remainingAmount), 0) FROM StaffCommissions s
                WHERE s.barStaff.uid = :staff AND s.branchUid = :branch AND s.isActive = true AND s.remainingAmount > 0
                """, Number.class).setParameter("staff", who).setParameter("branch", branch).getSingleResult();

        // Half of the bills a bodaboda brought went to his code (owner, 2026-12-07).
        List<Object[]> toCodes = em.createQuery("""
                SELECT r.createdAt, r.referrerUid, COALESCE(SUM(r.referrerAmount), 0), COUNT(DISTINCT r.barSales.salesOpened.uid)
                FROM BarReports r
                WHERE r.barStaff.uid = :staff AND r.branchUid = :branch AND r.isActive = true
                  AND r.referrerUid IS NOT NULL AND r.createdAt >= :from
                GROUP BY r.createdAt, r.referrerUid
                """, Object[].class)
                .setParameter("staff", who).setParameter("branch", branch).setParameter("from", from)
                .getResultList();
        long[] codes = new long[5]; // today, week, month, last month, year
        Map<String, long[]> byRider = new LinkedHashMap<>(); // this month: amount, bills
        for (Object[] r : toCodes) {
            LocalDate d = (LocalDate) r[0];
            long amt = num(r[2]);
            if (d.equals(today)) codes[0] += amt;
            if (!d.isBefore(weekStart)) codes[1] += amt;
            if (!d.isBefore(monthStart)) {
                codes[2] += amt;
                long[] b = byRider.computeIfAbsent((String) r[1], k -> new long[2]);
                b[0] += amt;
                b[1] += num(r[3]);
            }
            if (!d.isBefore(lastMonthStart) && d.isBefore(monthStart)) codes[3] += amt;
            if (!d.isBefore(yearStart)) codes[4] += amt;
        }
        List<Map<String, Object>> riders = new ArrayList<>();
        for (var e : byRider.entrySet()) {
            Map<String, Object> m = new LinkedHashMap<>();
            barStaffRepository.findBarStaffByUID(e.getKey(), branch).ifPresent(b -> {
                m.put("code", b.getStaffCode());
                m.put("name", (Objects.toString(b.getFirstName(), "") + " " + Objects.toString(b.getLastName(), "")).trim());
            });
            m.put("amount", e.getValue()[0]);
            m.put("bills", e.getValue()[1]);
            riders.add(m);
        }
        riders.sort((a, b) -> Long.compare((long) b.get("amount"), (long) a.get("amount")));
        Map<String, Object> toCodesOut = new LinkedHashMap<>();
        toCodesOut.put("today", codes[0]);
        toCodesOut.put("week", codes[1]);
        toCodesOut.put("month", codes[2]);
        toCodesOut.put("lastMonth", codes[3]);
        toCodesOut.put("year", codes[4]);
        toCodesOut.put("riders", riders);

        // Asante (owner, 2026-12-15): thank-yous customers sent to the bar's number for this waiter.
        long[] ty = new long[4]; // today, week, month, owed
        List<Map<String, Object>> tyLines = new ArrayList<>();
        for (var c : callRepository.findAsante(branch, from.atStartOfDay())) {
            if (!who.equals(c.getStaffUid())) continue;
            long a = c.getPayAmount() == null ? 0 : c.getPayAmount();
            LocalDate d = c.getCalledAt().toLocalDate();
            if (d.equals(today)) ty[0] += a;
            if (!d.isBefore(weekStart)) ty[1] += a;
            if (!d.isBefore(monthStart)) ty[2] += a;
            if (!d.isBefore(today.minusDays(DAYS - 1)) && tyLines.size() < 50) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("at", c.getCalledAt());
                m.put("amount", a);
                m.put("billCode", c.getBillCode());
                m.put("paid", c.getTipPaidAt() != null);
                tyLines.add(m);
            }
        }
        for (var c : callRepository.findAsanteOwed(branch))
            if (who.equals(c.getStaffUid())) ty[3] += c.getPayAmount() == null ? 0 : c.getPayAmount();
        Map<String, Object> asante = new LinkedHashMap<>();
        asante.put("today", ty[0]);
        asante.put("week", ty[1]);
        asante.put("month", ty[2]);
        asante.put("owed", ty[3]);
        asante.put("lines", tyLines);

        BarStaff s = staff.get();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("asante", asante);
        out.put("toCodes", toCodesOut);
        out.put("name", (Objects.toString(s.getFirstName(), "") + " " + Objects.toString(s.getLastName(), "")).trim());
        out.put("today", sums(tday));
        out.put("week", sums(week));
        out.put("month", sums(month));
        out.put("lastMonth", sums(lastMonth));
        out.put("year", sums(year));
        out.put("owedAll", owedAll == null ? 0 : owedAll.longValue());
        out.put("days", days);
        return ResponseEntity.ok(Map.of("data", out));
    }

    private static void add(long[] into, long[] v) {
        for (int i = 0; i < v.length; i++) into[i] += v[i];
    }

    private static Map<String, Object> sums(long[] v) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("earned", v[0]);
        m.put("paid", v[1]);
        m.put("loss", v[2]);
        m.put("bonus", v[3]);
        m.put("owed", v[4]);
        return m;
    }

    private static long num(Object o) {
        return o instanceof Number n ? n.longValue() : 0L;
    }
}
