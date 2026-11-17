package com.midland.bar.Hq;

import com.midland.bar.Monitoring.Model.ErrorLog;
import com.midland.bar.Payment.Dto.PayrollDTO;
import com.midland.bar.Payment.Service.PayrollService;
import com.midland.bar.Uaa.Model.User;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import com.midland.bar.Setting.Model.Branch;
import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * What MidlandHQ shows as "Malipo ya wateja" and "Makosa" (owner, 2026-11-17):
 * every customer payment taken in any branch, and every error the system
 * recorded (error_logs). Read only.
 *
 * Payments: bill payments + debt repayments. Bills settled with deni (paid
 * later as a debt repayment) or ofa (a free offer) are left out, so nothing is
 * counted twice or counted as money that never came in.
 */
@Service
@RequiredArgsConstructor
public class HqActivityService {

    static final int MAX_ROWS = 2000;

    private final EntityManager em;
    private final PayrollService payrollService;

    /** One kind of payment: rows = uid, branchUid, ref, method, amount, at, by[, customer]; totals = branchUid, method, sum, count. */
    private record Source(String kind, String rows, String totals) {
    }

    private static final String NOT_MONEY = "('deni', 'ofa')";

    private static final List<Source> SOURCES = List.of(
            new Source("BILL", """
                    SELECT p.uid, p.branchUid, s.salesCode, p.method, p.amount, p.receivedAt, p.receivedBy, p.customerName
                    FROM BillPayment p LEFT JOIN p.salesOpened s
                    WHERE p.receivedAt >= :start AND p.receivedAt < :end AND (p.isActive IS NULL OR p.isActive = true)
                      AND LOWER(COALESCE(p.method, 'cash')) NOT IN %s {B}
                    ORDER BY p.receivedAt DESC
                    """.formatted(NOT_MONEY), """
                    SELECT p.branchUid, UPPER(COALESCE(p.method, 'CASH')), SUM(COALESCE(p.amount, 0)), COUNT(p)
                    FROM BillPayment p
                    WHERE p.receivedAt >= :start AND p.receivedAt < :end AND (p.isActive IS NULL OR p.isActive = true)
                      AND LOWER(COALESCE(p.method, 'cash')) NOT IN %s {B}
                    GROUP BY p.branchUid, UPPER(COALESCE(p.method, 'CASH'))
                    """.formatted(NOT_MONEY)),
            new Source("DEBT", """
                    SELECT p.uid, p.branchUid, p.billCode, p.method, p.amount, p.entryAt, p.entryByName
                    FROM DebtEntry p
                    WHERE p.kind = 'PAYMENT' AND p.entryAt >= :start AND p.entryAt < :end
                      AND (p.isActive IS NULL OR p.isActive = true) {B}
                    ORDER BY p.entryAt DESC
                    """, """
                    SELECT p.branchUid, UPPER(COALESCE(p.method, 'CASH')), SUM(COALESCE(p.amount, 0)), COUNT(p)
                    FROM DebtEntry p
                    WHERE p.kind = 'PAYMENT' AND p.entryAt >= :start AND p.entryAt < :end
                      AND (p.isActive IS NULL OR p.isActive = true) {B}
                    GROUP BY p.branchUid, UPPER(COALESCE(p.method, 'CASH'))
                    """)
    );

    @Transactional(readOnly = true)
    public Map<String, Object> payments(LocalDate from, LocalDate to, String branchCode, int limit) {
        int max = Math.max(1, Math.min(limit <= 0 ? 500 : limit, MAX_ROWS));
        LocalDateTime start = from.atStartOfDay(), end = to.plusDays(1).atStartOfDay();
        Map<String, Branch> branches = branches();
        String branchUid = null;
        if (branchCode != null && !branchCode.isBlank()) {
            branchUid = branches.values().stream().filter(b -> branchCode.equalsIgnoreCase(b.getBranchCode()))
                    .map(Branch::getUid).findFirst().orElse("-none-");
        }

        List<Map<String, Object>> rows = new ArrayList<>();
        Map<String, Long> byMethod = new LinkedHashMap<>(), byKind = new LinkedHashMap<>();
        Map<String, Map<String, Object>> byBranch = new LinkedHashMap<>();
        long total = 0, count = 0;

        for (Source s : SOURCES) {
            for (Object[] x : query(s.rows(), branchUid, start, end).setMaxResults(max).getResultList()) {
                Branch b = branches.get(String.valueOf(x[1]));
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("uid", x[0]);
                m.put("kind", s.kind());
                m.put("branchCode", b == null ? null : b.getBranchCode());
                m.put("branchName", b == null ? null : b.getBranchName());
                m.put("ref", x[2]);
                m.put("method", x[3] == null ? "CASH" : String.valueOf(x[3]).toUpperCase());
                m.put("amount", num(x[4]));
                m.put("paidAt", x[5] == null ? null : x[5].toString());
                m.put("receivedBy", x[6]);
                m.put("customerName", x.length > 7 ? x[7] : null);
                rows.add(m);
            }
            for (Object[] x : query(s.totals(), branchUid, start, end).getResultList()) {
                long sum = num(x[2]), n = num(x[3]);
                String method = x[1] == null || String.valueOf(x[1]).isBlank() ? "CASH" : String.valueOf(x[1]);
                byMethod.merge(method, sum, Long::sum);
                byKind.merge(s.kind(), sum, Long::sum);
                Branch b = branches.get(String.valueOf(x[0]));
                String code = b == null ? "?" : b.getBranchCode();
                Map<String, Object> br = byBranch.computeIfAbsent(code, k -> {
                    Map<String, Object> z = new LinkedHashMap<>();
                    z.put("branchCode", k);
                    z.put("branchName", b == null ? null : b.getBranchName());
                    z.put("amount", 0L);
                    z.put("count", 0L);
                    return z;
                });
                br.put("amount", (Long) br.get("amount") + sum);
                br.put("count", (Long) br.get("count") + n);
                total += sum;
                count += n;
            }
        }
        rows.sort(Comparator.comparing((Map<String, Object> m) -> String.valueOf(m.get("paidAt"))).reversed());
        if (rows.size() > max) rows = new ArrayList<>(rows.subList(0, max));

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("system", HqKey.SYSTEM);
        out.put("from", from.toString());
        out.put("to", to.toString());
        out.put("total", total);
        out.put("count", count);
        out.put("byMethod", byMethod);
        out.put("byKind", byKind);
        out.put("byBranch", new ArrayList<>(byBranch.values()));
        out.put("rows", rows);
        out.put("truncated", count > rows.size());
        return out;
    }

    /** Errors recorded since a moment, newest first. */
    @Transactional(readOnly = true)
    public Map<String, Object> errors(LocalDateTime since, int limit) {
        int max = Math.max(1, Math.min(limit <= 0 ? 200 : limit, 1000));
        List<Map<String, Object>> rows = new ArrayList<>();
        for (ErrorLog e : em.createQuery("""
                SELECT e FROM ErrorLog e WHERE e.occurredAt >= :since ORDER BY e.occurredAt DESC
                """, ErrorLog.class).setParameter("since", since).setMaxResults(max).getResultList()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("uid", e.getUid());
            m.put("occurredAt", e.getOccurredAt() == null ? null : e.getOccurredAt().toString());
            m.put("source", e.getSource());
            m.put("level", e.getLevel());
            m.put("message", e.getMessage());
            m.put("exceptionType", e.getExceptionType());
            m.put("path", e.getPath());
            m.put("httpMethod", e.getHttpMethod());
            m.put("username", e.getUsername());
            m.put("branchName", e.getBranchName());
            String st = e.getStackTrace();
            m.put("stackTrace", st == null ? null : st.length() > 3000 ? st.substring(0, 3000) : st);
            rows.add(m);
        }
        Long count = em.createQuery("SELECT COUNT(e) FROM ErrorLog e WHERE e.occurredAt >= :since", Long.class)
                .setParameter("since", since).getSingleResult();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("system", HqKey.SYSTEM);
        out.put("since", since.toString());
        out.put("count", count);
        out.put("rows", rows);
        return out;
    }

    /**
     * The month's commission split (ROOT / DIRECTOR / STAFF, per person) exactly
     * as this system's own Payroll page shows it, with each person's username so
     * HQ can put one person's shares from every system on one line.
     */
    @Transactional(readOnly = true)
    public Map<String, Object> payroll(Integer year, Integer month) {
        // The payroll services read "who is asking" (and show everything only to
        // the platform's ROOT). HQ asks with its key, so the read runs as this
        // system's ROOT account for the length of the call - read only.
        List<User> roots = em.createQuery("SELECT u FROM User u WHERE u.isRoot = true ORDER BY u.createdAt", User.class)
                .setMaxResults(1).getResultList();
        if (roots.isEmpty())
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.NOT_FOUND, "NO_ROOT");
        SecurityContext before = SecurityContextHolder.getContext();
        SecurityContext ctx = SecurityContextHolder.createEmptyContext();
        ctx.setAuthentication(new UsernamePasswordAuthenticationToken(roots.get(0), null, List.of()));
        SecurityContextHolder.setContext(ctx);
        PayrollDTO p;
        try {
            p = payrollService.findPayroll(year, month).getData();
        } finally {
            SecurityContextHolder.setContext(before);
        }
        Map<String, String> usernames = new LinkedHashMap<>();
        List<String> uids = p.getLines() == null ? List.of()
                : p.getLines().stream().map(l -> l.getUid()).filter(java.util.Objects::nonNull).toList();
        if (!uids.isEmpty())
            for (Object[] x : em.createQuery("SELECT u.uid, u.username FROM User u WHERE u.uid IN :ids", Object[].class)
                    .setParameter("ids", uids).getResultList())
                usernames.put(String.valueOf(x[0]), x[1] == null ? null : String.valueOf(x[1]));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("system", HqKey.SYSTEM);
        out.put("payroll", p);
        out.put("usernames", usernames);
        return out;
    }

    private TypedQuery<Object[]> query(String jpql, String branchUid, LocalDateTime start, LocalDateTime end) {
        TypedQuery<Object[]> q = em.createQuery(jpql.replace("{B}", branchUid == null ? "" : "AND p.branchUid = :b"), Object[].class)
                .setParameter("start", start).setParameter("end", end);
        if (branchUid != null) q.setParameter("b", branchUid);
        return q;
    }

    private Map<String, Branch> branches() {
        Map<String, Branch> m = new LinkedHashMap<>();
        for (Branch b : em.createQuery("SELECT b FROM Branch b", Branch.class).getResultList())
            m.put(b.getUid(), b);
        return m;
    }

    private static long num(Object o) {
        if (o == null) return 0;
        if (o instanceof BigDecimal d) return d.longValue();
        if (o instanceof Number n) return n.longValue();
        return 0;
    }
}
