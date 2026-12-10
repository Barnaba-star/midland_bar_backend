package com.midland.bar.Bar.Referrer;

import com.midland.bar.Bar.Model.BarStaff;
import com.midland.bar.Bar.Model.SalesOpened;
import com.midland.bar.Bar.Projection.StaffCommissionTotalProjection;
import com.midland.bar.Bar.Repository.BarReportsRepository;
import com.midland.bar.Bar.Repository.BarStaffRepository;
import com.midland.bar.Bar.Repository.SalesOpenedRepository;
import com.midland.bar.Bar.Repository.StaffCommissionsRepository;
import com.midland.bar.Notification.Sms.Service.SmsService;
import com.midland.bar.Setting.Repository.BranchRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.security.SecureRandom;
import java.text.NumberFormat;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.*;

/**
 * How an agent (bodaboda, dalali) knows what happens while he is away
 * (owner, 2026-12-09): a short SMS when his code goes on a bill and when that
 * bill is paid, and his own page - /agent/{token}, no password - with his
 * bills, what he earned and what he is still owed.
 */
@Service
@Slf4j
@RequiredArgsConstructor
@SuppressWarnings("unchecked")
public class AgentNoticeService {

    static final String SMS_WELCOME = "AGENT_WELCOME";
    static final String SMS_ON_BILL = "AGENT_ON_BILL";
    static final String SMS_PAID = "AGENT_BILL_PAID";

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final String ALPHABET = "abcdefghijkmnpqrstuvwxyz23456789";

    private final BarStaffRepository barStaffRepository;
    private final SalesOpenedRepository salesOpenedRepository;
    private final BarReportsRepository barReportsRepository;
    private final StaffCommissionsRepository staffCommissionsRepository;
    private final BranchRepository branchRepository;
    private final SmsService smsService;

    @Value("${app.web-url:https://www.baronixtz.com}")
    private String webUrl;

    /** His page's token, made the first time it is needed. */
    public String tokenOf(BarStaff agent) {
        if (agent.getAgentToken() == null || agent.getAgentToken().isBlank()) {
            StringBuilder b = new StringBuilder();
            for (int i = 0; i < 16; i++)
                b.append(ALPHABET.charAt(RANDOM.nextInt(ALPHABET.length())));
            agent.setAgentToken(b.toString());
            barStaffRepository.save(agent);
        }
        return agent.getAgentToken();
    }

    public String linkOf(BarStaff agent) {
        String base = webUrl.endsWith("/") ? webUrl.substring(0, webUrl.length() - 1) : webUrl;
        return base + "/agent/" + tokenOf(agent);
    }

    private String branchName(String branchUid) {
        return branchUid == null ? "" : branchRepository.findById(branchUid).map(b -> b.getBranchName()).orElse("");
    }

    private static String tsh(long v) {
        return NumberFormat.getIntegerInstance(Locale.US).format(v);
    }

    /** Sent once the change is saved for good - a rolled-back bill texts nobody. */
    private void afterCommit(Runnable r) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    r.run();
                }
            });
        } else {
            r.run();
        }
    }

    private void text(String template, BarStaff agent, String body) {
        String uid = agent.getUid();
        String phone = agent.getPhoneNumber();
        afterCommit(() -> smsService.send(template, uid, phone, body, true));
    }

    /** A new agent: his code for good, and his page. */
    public void welcome(BarStaff agent) {
        try {
            String link = linkOf(agent);
            text(SMS_WELCOME, agent, "BaronixTZ " + branchName(agent.getBranchUid()) + ": Karibu " + agent.getFirstName()
                    + ". Code yako ya agent ni " + agent.getStaffCode() + ". Fuatilia bill zako na malipo: " + link);
        } catch (Exception e) {
            log.warn("Agent welcome SMS not queued: {}", e.getMessage());
        }
    }

    /** His code went on a bill. */
    public void onBill(SalesOpened bill, BarStaff agent) {
        try {
            String link = linkOf(agent);
            text(SMS_ON_BILL, agent, "BaronixTZ " + branchName(bill.getBranchUid()) + ": Umeingizwa kwenye bill " + bill.getSalesCode()
                    + (bill.getStaffName() == null ? "" : " ya " + bill.getStaffName())
                    + ". Bill ikilipwa unapata nusu ya commission. Fuatilia: " + link);
        } catch (Exception e) {
            log.warn("Agent on-bill SMS not queued: {}", e.getMessage());
        }
    }

    /** A bill with his code was paid: his share, and all he is owed now. */
    public void billPaid(SalesOpened bill) {
        if (bill == null || bill.getReferrerUid() == null)
            return;
        try {
            BarStaff agent = barStaffRepository.findById(bill.getReferrerUid()).orElse(null);
            if (agent == null)
                return;
            long share = barReportsRepository.referrerShareOfBill(agent.getUid(), bill.getUid());
            long owed = owedNow(agent);
            text(SMS_PAID, agent, "BaronixTZ " + branchName(bill.getBranchUid()) + ": Bill " + bill.getSalesCode()
                    + " imelipwa. Umepata Tsh " + tsh(share) + ". Unadai jumla Tsh " + tsh(Math.max(0, owed))
                    + " - chukua kwa mhasibu. " + linkOf(agent));
        } catch (Exception e) {
            log.warn("Agent paid SMS not queued: {}", e.getMessage());
        }
    }

    private Optional<StaffCommissionTotalProjection> totals(BarStaff agent, LocalDate from, LocalDate to) {
        return staffCommissionsRepository.findStaffCommissionTotals(agent.getBranchUid(), from, to).stream()
                .filter(t -> agent.getUid().equals(t.getStaffUid())).findFirst();
    }

    private long owedNow(BarStaff agent) {
        return totals(agent, LocalDate.of(2000, 1, 1), LocalDate.now()).map(t -> t.getRemainingAmount() == null ? 0L : t.getRemainingAmount()).orElse(0L);
    }

    private static long n(Long v) {
        return v == null ? 0 : v;
    }

    /** One branch's part of his page: totals and bills of the last 30 days there. */
    private Map<String, Object> branchPart(BarStaff agent) {
        LocalDate today = LocalDate.now();
        Map<String, Object> v = new LinkedHashMap<>();
        v.put("branchName", branchName(agent.getBranchUid()));
        v.put("today", totals(agent, today, today).map(t -> n(t.getTotalAmount())).orElse(0L));
        v.put("week", totals(agent, today.with(DayOfWeek.MONDAY), today).map(t -> n(t.getTotalAmount())).orElse(0L));
        v.put("month", totals(agent, today.withDayOfMonth(1), today).map(t -> n(t.getTotalAmount())).orElse(0L));
        var all = totals(agent, LocalDate.of(2000, 1, 1), today);
        v.put("earned", all.map(t -> n(t.getTotalAmount())).orElse(0L));
        v.put("paid", all.map(t -> n(t.getPaidAmount())).orElse(0L));
        v.put("owed", Math.max(0, all.map(t -> n(t.getRemainingAmount())).orElse(0L)));
        LocalDate from = today.minusDays(30);
        Map<String, Long> shares = new HashMap<>();
        for (Object[] r : barReportsRepository.referrerShares(agent.getUid(), from))
            shares.put((String) r[0], r[1] == null ? 0 : ((Number) r[1]).longValue());
        List<Map<String, Object>> bills = new ArrayList<>();
        for (SalesOpened b : salesOpenedRepository.findByReferrerSince(agent.getUid(), from)) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("code", b.getSalesCode());
            m.put("waiter", b.getStaffName());
            m.put("day", b.getCreatedAt() == null ? null : b.getCreatedAt().toString());
            m.put("paid", "PAID".equals(b.getPaymentStatus()));
            m.put("share", shares.getOrDefault(b.getUid(), 0L));
            m.put("branchName", v.get("branchName"));
            bills.add(m);
        }
        v.put("bills", bills);
        return v;
    }

    /**
     * His page: who he is and, for every branch of the owner where he is an
     * agent (one token, one code), what he earned, was paid and is owed there -
     * plus the sums (owner, 2026-12-10).
     */
    public Optional<Map<String, Object>> page(String token) {
        if (token == null || token.length() < 10)
            return Optional.empty();
        List<BarStaff> rows = barStaffRepository.findByAgentToken(token);
        if (rows.isEmpty())
            return Optional.empty();
        BarStaff first = rows.get(0);
        Map<String, Object> v = new LinkedHashMap<>();
        v.put("name", ReferrerService.view(first).get("name"));
        v.put("code", first.getStaffCode());
        List<Map<String, Object>> parts = new ArrayList<>();
        for (BarStaff r : rows)
            parts.add(branchPart(r));
        v.put("branchName", parts.size() == 1 ? parts.get(0).get("branchName") : parts.size() + " branch");
        for (String k : List.of("today", "week", "month", "earned", "paid", "owed"))
            v.put(k, parts.stream().mapToLong(p -> ((Number) p.get(k)).longValue()).sum());
        List<Map<String, Object>> bills = new ArrayList<>();
        parts.forEach(p -> bills.addAll((List<Map<String, Object>>) p.get("bills")));
        bills.sort((a, b) -> String.valueOf(b.get("day")).compareTo(String.valueOf(a.get("day"))));
        v.put("bills", bills);
        parts.forEach(p -> p.remove("bills"));
        v.put("branches", parts);
        return Optional.of(v);
    }

    // ---- His own sign-in: code + phone (owner, 2026-12-10) ----

    private static final int MAX_TRIES = 5;
    private static final long BLOCK_MS = 15 * 60_000L;
    private final Map<String, long[]> tries = new java.util.concurrent.ConcurrentHashMap<>();

    private boolean blocked(String key) {
        long[] t = tries.get(key);
        if (t == null)
            return false;
        if (System.currentTimeMillis() - t[1] > BLOCK_MS) {
            tries.remove(key);
            return false;
        }
        return t[0] >= MAX_TRIES;
    }

    private void failed(String key) {
        if (tries.size() > 20_000)
            tries.clear();
        tries.compute(key, (k, t) -> t == null || System.currentTimeMillis() - t[1] > BLOCK_MS
                ? new long[]{1, System.currentTimeMillis()} : new long[]{t[0] + 1, t[1]});
    }

    /** His code and his phone number: the token of his page, or why not. Five misses = wait 15 minutes. */
    public Map<String, Object> login(String code, String phone, String ip) {
        String c = code == null ? "" : code.trim().toUpperCase().replaceAll("\\s+", "");
        if (c.matches("\\d{4}"))
            c = "B" + c;
        String p = SmsService.normalise(phone);
        String ipKey = "ip:" + (ip == null ? "?" : ip);
        String codeKey = "code:" + c;
        Map<String, Object> out = new LinkedHashMap<>();
        if (blocked(ipKey) || blocked(codeKey)) {
            out.put("error", "Umejaribu mara nyingi. Subiri dakika 15 ujaribu tena.");
            return out;
        }
        if (c.isEmpty() || p == null) {
            out.put("error", "Andika code yako na namba yako ya simu.");
            return out;
        }
        for (BarStaff s : barStaffRepository.findReferrersByCodeAnyBranch(c)) {
            if (p.equals(SmsService.normalise(s.getPhoneNumber()))) {
                tries.remove(ipKey);
                tries.remove(codeKey);
                out.put("token", tokenOf(s));
                return out;
            }
        }
        failed(ipKey);
        failed(codeKey);
        out.put("error", "Code au namba ya simu si sahihi.");
        return out;
    }

    /** A home-screen icon that opens straight on his page. */
    public Optional<Map<String, Object>> manifest(String token) {
        if (token == null || barStaffRepository.findByAgentToken(token).isEmpty())
            return Optional.empty();
        String base = webUrl.endsWith("/") ? webUrl.substring(0, webUrl.length() - 1) : webUrl;
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", "/agent/" + token);
        m.put("name", "BaronixTZ Agent");
        m.put("short_name", "Agent");
        m.put("start_url", base + "/agent/" + token);
        m.put("scope", base + "/agent/");
        m.put("display", "standalone");
        m.put("background_color", "#0e0c0a");
        m.put("theme_color", "#2b2118");
        m.put("icons", List.of(
                Map.of("src", base + "/baronix-b-192.png", "sizes", "192x192", "type", "image/png"),
                Map.of("src", base + "/baronix-b-512.png", "sizes", "512x512", "type", "image/png")));
        return Optional.of(m);
    }
}
