package com.midland.bar.Hq;

import com.midland.bar.Payment.Model.CommissionPayout;
import com.midland.bar.Payment.Model.SubscriptionPayment;
import com.midland.bar.Setting.Model.Branch;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Midland's own income from this system: what branches paid for the service
 * (subscription_payments) in a period, and where every branch's subscription
 * stands today. This - not the branches' own sales - is what MidlandHQ calls
 * revenue (owner, 2026-11-15).
 */
@Service
@RequiredArgsConstructor
public class HqSubscriptionService {

    private final EntityManager em;

    @Transactional(readOnly = true)
    public Map<String, Object> subscriptions(LocalDate from, LocalDate to) {
        List<Map<String, Object>> payments = new ArrayList<>();
        for (SubscriptionPayment p : em.createQuery("""
                SELECT p FROM SubscriptionPayment p
                WHERE p.paidAt >= :from AND p.paidAt <= :to AND (p.isActive IS NULL OR p.isActive = true)
                ORDER BY p.paidAt DESC
                """, SubscriptionPayment.class).setParameter("from", from).setParameter("to", to).getResultList()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("reference", p.getReference());
            m.put("branchCode", p.getBranchCode());
            m.put("branchName", p.getBranchName());
            m.put("amount", p.getAmount() == null ? 0 : p.getAmount());
            m.put("months", p.getMonths());
            m.put("paidAt", p.getPaidAt() == null ? null : p.getPaidAt().toString());
            m.put("staffName", p.getStaffName());
            m.put("commissionAmount", p.getCommissionAmount() == null ? 0 : p.getCommissionAmount());
            payments.add(m);
        }

        // Midland's spending: commission actually handed over (staff, director, root) in the period.
        List<Map<String, Object>> payouts = new ArrayList<>();
        for (CommissionPayout c : em.createQuery("""
                SELECT c FROM CommissionPayout c
                WHERE c.paidAt >= :from AND c.paidAt <= :to AND (c.isActive IS NULL OR c.isActive = true)
                ORDER BY c.paidAt DESC
                """, CommissionPayout.class).setParameter("from", from).setParameter("to", to).getResultList()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("roleCode", c.getRoleCode() == null ? "STAFF" : c.getRoleCode());
            m.put("staffName", c.getStaffName());
            m.put("amount", c.getAmount() == null ? 0 : c.getAmount());
            m.put("paidAt", c.getPaidAt() == null ? null : c.getPaidAt().toString());
            m.put("periodYear", c.getPeriodYear());
            m.put("periodMonth", c.getPeriodMonth());
            m.put("paidByName", c.getPaidByName());
            m.put("note", c.getNote());
            payouts.add(m);
        }

        LocalDate today = LocalDate.now();
        List<Map<String, Object>> branches = new ArrayList<>();
        for (Branch b : em.createQuery("SELECT b FROM Branch b WHERE b.isActive = true ORDER BY b.branchName", Branch.class)
                .getResultList()) {
            if ("ROOT".equalsIgnoreCase(b.getBranchCode()))
                continue; // the main office pays nobody
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("branchCode", b.getBranchCode());
            m.put("branchName", b.getBranchName());
            m.put("status", b.getSubscriptionStatus());
            m.put("monthlyAmount", b.getSubscriptionAmount());
            m.put("openSubscription", b.getOpenSubscription() == null ? null : b.getOpenSubscription().toString());
            m.put("closeSubscription", b.getCloseSubscription() == null ? null : b.getCloseSubscription().toString());
            m.put("daysLeft", b.getCloseSubscription() == null ? null : ChronoUnit.DAYS.between(today, b.getCloseSubscription()));
            branches.add(m);
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("system", HqKey.SYSTEM);
        out.put("systemName", HqKey.SYSTEM_NAME);
        out.put("from", from.toString());
        out.put("to", to.toString());
        out.put("payments", payments);
        out.put("payouts", payouts);
        out.put("branches", branches);
        return out;
    }
}
