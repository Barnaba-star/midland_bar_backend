package com.midland.bar.Hq;

import com.midland.bar.Setting.Model.Branch;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Every branch's money for a period, in the shape MidlandHQ reads from every
 * system. The figures are the ones this system's own reports show:
 * revenue = the eleven commission buckets (as the revenue report and home page),
 * payments = bill payments by method, expenses = money spent out of the pots.
 */
@Service
@RequiredArgsConstructor
public class HqSummaryService {

    private final EntityManager em;

    @Transactional(readOnly = true)
    public Map<String, Object> summary(LocalDate from, LocalDate to) {
        var start = from.atStartOfDay();
        var end = to.plusDays(1).atStartOfDay();

        Map<String, Map<String, Object>> rows = new LinkedHashMap<>();
        List<Branch> branches = em.createQuery(
                "SELECT b FROM Branch b WHERE b.isActive = true ORDER BY b.branchName", Branch.class).getResultList();
        for (Branch b : branches) {
            if ("ROOT".equalsIgnoreCase(b.getBranchCode()))
                continue; // the main office sells nothing
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("branchUid", b.getUid());
            r.put("branchCode", b.getBranchCode());
            r.put("branchName", b.getBranchName());
            r.put("revenue", 0L);
            r.put("payments", new LinkedHashMap<String, Long>());
            r.put("paymentsTotal", 0L);
            r.put("refunds", 0L);
            r.put("expenses", 0L);
            r.put("billsPaid", 0L);
            r.put("openBills", 0L);
            r.put("openBillsAmount", 0L);
            r.put("debtOutstanding", 0L);
            r.put("debtCharged", 0L);
            r.put("debtCollected", 0L);
            rows.put(b.getUid(), r);
        }

        for (Object[] x : em.createQuery("""
                SELECT r.branchUid, SUM(COALESCE(r.traAmount,0) + COALESCE(r.ownerAmount,0) + COALESCE(r.staffAmount,0)
                     + COALESCE(r.emergencyAmount,0) + COALESCE(r.othersAmount,0) + COALESCE(r.loanAmount,0)
                     + COALESCE(r.rentAmount,0) + COALESCE(r.waterAmount,0) + COALESCE(r.lukuAmount,0)
                     + COALESCE(r.stockPurchaseAmount,0) + COALESCE(r.maintenanceAmount,0))
                FROM BarReports r WHERE r.createdAt >= :from AND r.createdAt <= :to GROUP BY r.branchUid
                """, Object[].class).setParameter("from", from).setParameter("to", to).getResultList())
            put(rows, x[0], "revenue", num(x[1]));

        for (Object[] x : em.createQuery("""
                SELECT p.branchUid, UPPER(COALESCE(p.method, 'CASH')), SUM(COALESCE(p.amount,0))
                FROM BillPayment p WHERE p.receivedAt >= :start AND p.receivedAt < :end
                GROUP BY p.branchUid, UPPER(COALESCE(p.method, 'CASH'))
                """, Object[].class).setParameter("start", start).setParameter("end", end).getResultList()) {
            Map<String, Object> r = rows.get(String.valueOf(x[0]));
            if (r == null) continue;
            @SuppressWarnings("unchecked")
            Map<String, Long> m = (Map<String, Long>) r.get("payments");
            m.merge(String.valueOf(x[1]), num(x[2]), Long::sum);
            r.put("paymentsTotal", (Long) r.get("paymentsTotal") + num(x[2]));
        }

        for (Object[] x : em.createQuery("""
                SELECT f.branchUid, SUM(COALESCE(f.amount,0)) FROM BillRefund f
                WHERE f.status = 'APPROVED' AND f.decidedAt >= :start AND f.decidedAt < :end GROUP BY f.branchUid
                """, Object[].class).setParameter("start", start).setParameter("end", end).getResultList())
            put(rows, x[0], "refunds", num(x[1]));

        for (Object[] x : em.createQuery("""
                SELECT d.incomeExpenses.branchUid, SUM(COALESCE(d.spendAmount,0)) FROM IncomeExpensesDescription d
                WHERE d.descriptionDate >= :from AND d.descriptionDate <= :to GROUP BY d.incomeExpenses.branchUid
                """, Object[].class).setParameter("from", from).setParameter("to", to).getResultList())
            put(rows, x[0], "expenses", num(x[1]));

        for (Object[] x : em.createQuery("""
                SELECT s.branchUid, COUNT(s) FROM SalesOpened s
                WHERE s.paymentStatus = 'PAID' AND s.paidAt >= :start AND s.paidAt < :end GROUP BY s.branchUid
                """, Object[].class).setParameter("start", start).setParameter("end", end).getResultList())
            put(rows, x[0], "billsPaid", num(x[1]));

        for (Object[] x : em.createQuery("""
                SELECT s.branchUid, COUNT(s), SUM(COALESCE(s.bill,0) - COALESCE(s.paidAmount,0)) FROM SalesOpened s
                WHERE s.paymentStatus = 'PENDING' GROUP BY s.branchUid
                """, Object[].class).getResultList()) {
            put(rows, x[0], "openBills", num(x[1]));
            put(rows, x[0], "openBillsAmount", num(x[2]));
        }

        for (Object[] x : em.createQuery("""
                SELECT e.branchUid, SUM(CASE WHEN e.kind = 'CHARGE' THEN e.amount ELSE -e.amount END) FROM DebtEntry e
                GROUP BY e.branchUid
                """, Object[].class).getResultList())
            put(rows, x[0], "debtOutstanding", num(x[1]));

        for (Object[] x : em.createQuery("""
                SELECT e.branchUid, e.kind, SUM(e.amount) FROM DebtEntry e
                WHERE e.entryAt >= :start AND e.entryAt < :end AND e.kind IN ('CHARGE', 'PAYMENT')
                GROUP BY e.branchUid, e.kind
                """, Object[].class).setParameter("start", start).setParameter("end", end).getResultList())
            put(rows, x[0], "CHARGE".equals(x[1]) ? "debtCharged" : "debtCollected", num(x[2]));

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("system", HqKey.SYSTEM);
        out.put("systemName", HqKey.SYSTEM_NAME);
        out.put("from", from.toString());
        out.put("to", to.toString());
        out.put("branches", new ArrayList<>(rows.values()));
        return out;
    }

    private static void put(Map<String, Map<String, Object>> rows, Object branchUid, String key, long value) {
        Map<String, Object> r = rows.get(String.valueOf(branchUid));
        if (r != null)
            r.put(key, value);
    }

    private static long num(Object o) {
        if (o == null) return 0;
        if (o instanceof BigDecimal d) return d.longValue();
        if (o instanceof Number n) return n.longValue();
        return 0;
    }
}
