package com.midland.bar.Bar.Table;

import com.midland.bar.Config.Security.LoggerUser;
import com.midland.bar.Utils.Responses.Response;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

/**
 * Asante (owner, 2026-12-15): thank-yous customers sent for waiters to the
 * bar's Lipa Namba, confirmed by the cashier. The bar holds the money and
 * hands it to each waiter; here managers see what is owed and mark it paid.
 */
@RestController
@RequestMapping("/bar/asante")
@RequiredArgsConstructor
public class AsanteController {

    private final TableCallRepository callRepository;

    /** Per waiter: today, this month, still owed; and the latest thank-yous. */
    @PreAuthorize("@authChecker.hasPermissionOrRoot('PAY_STAFF')")
    @GetMapping
    public Response<Map<String, Object>> summary(@RequestParam(defaultValue = "31") int days) {
        String branch = LoggerUser.getBranchUIDOrMain();
        int d = Math.max(1, Math.min(days, 366));
        LocalDate today = LocalDate.now();
        LocalDate monthStart = today.withDayOfMonth(1);
        LocalDateTime since = today.minusDays(d - 1L).atStartOfDay();
        if (monthStart.atStartOfDay().isBefore(since)) since = monthStart.atStartOfDay();

        Map<String, Map<String, Object>> by = new LinkedHashMap<>();
        java.util.function.Function<TableCall, Map<String, Object>> row = c -> by.computeIfAbsent(c.getStaffUid(), k -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("staffUid", k);
            m.put("name", c.getStaffName());
            m.put("today", 0L);
            m.put("month", 0L);
            m.put("owed", 0L);
            m.put("count", 0L);
            return m;
        });
        List<TableCall> recent = callRepository.findAsante(branch, since);
        for (TableCall c : recent) {
            if (c.getStaffUid() == null) continue;
            var m = row.apply(c);
            long a = c.getPayAmount() == null ? 0 : c.getPayAmount();
            LocalDate day = c.getCalledAt().toLocalDate();
            if (day.equals(today)) m.put("today", (long) m.get("today") + a);
            if (!day.isBefore(monthStart)) m.put("month", (long) m.get("month") + a);
            m.put("count", (long) m.get("count") + 1);
        }
        for (TableCall c : callRepository.findAsanteOwed(branch)) {
            if (c.getStaffUid() == null) continue;
            var m = row.apply(c);
            m.put("owed", (long) m.get("owed") + (c.getPayAmount() == null ? 0 : c.getPayAmount()));
        }
        List<Map<String, Object>> staff = new ArrayList<>(by.values());
        staff.sort((a, b) -> Long.compare((long) b.get("owed"), (long) a.get("owed")));
        List<Map<String, Object>> lines = recent.stream().limit(200).map(AsanteController::line).toList();

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("staff", staff);
        out.put("lines", lines);
        out.put("owed", staff.stream().mapToLong(m -> (long) m.get("owed")).sum());
        out.put("month", staff.stream().mapToLong(m -> (long) m.get("month")).sum());
        out.put("today", staff.stream().mapToLong(m -> (long) m.get("today")).sum());
        return new Response<>(out);
    }

    /** The bar handed this waiter every thank-you still owed to them. */
    @PreAuthorize("@authChecker.hasPermissionOrRoot('PAY_STAFF')")
    @Transactional
    @PostMapping("/pay/{staffUid}")
    public Response<Map<String, Object>> pay(@PathVariable String staffUid) {
        String branch = LoggerUser.getBranchUIDOrMain();
        LocalDateTime now = LocalDateTime.now();
        long total = 0;
        int n = 0;
        for (TableCall c : callRepository.findAsanteOwed(branch)) {
            if (!staffUid.equals(c.getStaffUid())) continue;
            c.setTipPaidAt(now);
            c.setTipPaidBy(LoggerUser.getEmail());
            callRepository.save(c);
            total += c.getPayAmount() == null ? 0 : c.getPayAmount();
            n++;
        }
        if (n == 0)
            return new Response<>("Hakuna asante inayodaiwa");
        return new Response<>(Map.of("paid", total, "count", n));
    }

    static Map<String, Object> line(TableCall c) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("uid", c.getUid());
        m.put("at", c.getCalledAt());
        m.put("staffUid", c.getStaffUid());
        m.put("staffName", c.getStaffName());
        m.put("amount", c.getPayAmount());
        m.put("method", c.getPayMethod());
        m.put("ref", c.getPayRef());
        m.put("billCode", c.getBillCode());
        m.put("tableName", c.getTableName());
        m.put("paidAt", c.getTipPaidAt());
        return m;
    }
}
