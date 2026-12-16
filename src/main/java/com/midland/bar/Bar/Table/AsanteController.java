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
    private final com.midland.bar.Bar.Repository.SalesOpenedRepository salesOpenedRepository;
    private final com.midland.bar.Bar.Push.PushService pushService;

    /**
     * Paid more than the bill and the extra is a thank-you for its waiter
     * (owner, 2026-12-15): 34,000 bill, 39,000 paid - 5,000 asante. Any way of
     * paying, cash too (it is in the bar's drawer). The cashier took the money,
     * so it is confirmed at once and the waiter is told. {amount, method}
     */
    @PreAuthorize("@authChecker.hasPermissionOrRoot('SAVE_SALES')")
    @Transactional
    @PostMapping("/bill/{billUid}")
    public Response<Map<String, Object>> fromBill(@PathVariable String billUid, @RequestBody Map<String, Object> body) {
        if (com.midland.bar.Config.Security.StaffSession.active())
            return new Response<>("Cashier ndiye anaweka asante");
        String branch = LoggerUser.getBranchUIDOrMain();
        var bill = salesOpenedRepository.findById(billUid).filter(b -> branch.equals(b.getBranchUid())).orElse(null);
        if (bill == null)
            return new Response<>("Bill haipatikani");
        if (bill.getStaffUid() == null)
            return new Response<>("Bill hii haina mhudumu wa kumpa asante");
        int amount;
        try {
            amount = Integer.parseInt(String.valueOf(body == null ? "" : body.get("amount")).replaceAll("[^0-9]", ""));
        } catch (NumberFormatException e) {
            return new Response<>("Weka kiasi cha asante");
        }
        if (amount < 100 || amount > 500_000)
            return new Response<>("Kiasi cha asante si sahihi");
        String method = body.get("method") == null ? "cash" : String.valueOf(body.get("method"));
        if (method.length() > 20) method = method.substring(0, 20);
        LocalDateTime now = LocalDateTime.now();
        TableCall c = new TableCall();
        c.setBranchUid(branch);
        c.setTableUid(BillQrService.BILL_PREFIX + bill.getUid());
        String where = bill.getTableName() != null ? bill.getTableName() : "Bill " + bill.getSalesCode();
        c.setTableName(where.length() > 40 ? where.substring(0, 40) : where);
        c.setKind(TableCall.ASANTE);
        c.setPayMethod(method);
        c.setPayAmount(amount);
        c.setStaffUid(bill.getStaffUid());
        c.setStaffName(bill.getStaffName());
        c.setBillUid(bill.getUid());
        c.setBillCode(bill.getSalesCode());
        c.setNote("Asante kwa " + (bill.getStaffName() == null ? "mhudumu" : bill.getStaffName())
                + " · Bill " + bill.getSalesCode() + " · " + method + " · Tsh " + amount + " (kwenye malipo ya bill)");
        c.setCalledAt(now);
        c.setOutcome("CONFIRMED");
        c.setDoneAt(now);
        c.setDoneBy(LoggerUser.getEmail());
        callRepository.save(c);
        pushService.thank(branch, bill.getStaffUid(), bill.getUid(), "a" + c.getUid(),
                "Umepokea asante Tsh " + String.format("%,d", amount) + " kutoka bill " + bill.getSalesCode());
        return new Response<>(Map.of("uid", c.getUid(), "amount", amount, "staffName", String.valueOf(bill.getStaffName())));
    }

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
