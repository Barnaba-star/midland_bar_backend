package com.midland.bar.Setting.Mfumo;

import com.midland.bar.Bar.Model.Commission;
import com.midland.bar.Bar.Repository.BarReportsRepository;
import com.midland.bar.Bar.Repository.CommissionRepository;
import com.midland.bar.Config.Security.LoggerUser;
import com.midland.bar.Setting.Model.Branch;
import com.midland.bar.Setting.Repository.BranchRepository;
import com.midland.bar.Utils.Responses.Response;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.*;

/**
 * Mfumo - BaronixTZ's own commission (owner, 2026-12-10): the main office sets
 * a percent per branch; it is the 12th part of every service's split, inside
 * the 100%. For now it is only shown (no payment yet).
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class MfumoService {

    private final BranchRepository branchRepository;
    private final CommissionRepository commissionRepository;
    private final BarReportsRepository barReportsRepository;

    private static int n(Integer v) {
        return v == null ? 0 : v;
    }

    private static int othersOf(Commission c) {
        return n(c.getStaffPercent()) + n(c.getOwnerPercent()) + n(c.getTraPercent()) + n(c.getMaintenancePercent())
                + n(c.getEmergencyPercent()) + n(c.getOtherPercent()) + n(c.getRentPercent()) + n(c.getLoanPercent())
                + n(c.getLukuPercent()) + n(c.getWaterPercent()) + n(c.getStockPurchasePercent());
    }

    /** The caller's branch: its Mfumo % and how many services still need a new split for it. */
    public Response<Map<String, Object>> mine() {
        String b = LoggerUser.getBranchUID();
        int pct = branchRepository.findById(b).map(x -> n(x.getSystemPercent())).orElse(0);
        int behind = 0;
        for (Commission c : commissionRepository.findAllOfBranch(b))
            if (n(c.getSystemPercent()) != pct)
                behind++;
        Map<String, Object> v = new LinkedHashMap<>();
        v.put("percent", pct);
        v.put("needResplit", behind);
        return new Response<>(v);
    }

    /** Main office: every branch, its %, its sales and its Mfumo over the days. */
    public Response<List<Map<String, Object>>> list(LocalDate from, LocalDate to) {
        LocalDate f = from == null ? LocalDate.now().withDayOfMonth(1) : from;
        LocalDate t = to == null ? LocalDate.now() : to;
        Map<String, Object[]> sums = new HashMap<>();
        for (Object[] r : barReportsRepository.systemByBranch(f, t))
            sums.put((String) r[0], r);
        List<Map<String, Object>> out = new ArrayList<>();
        for (Branch b : branchRepository.findAll()) {
            if (Boolean.FALSE.equals(b.getIsActive()))
                continue;
            Object[] r = sums.get(b.getUid());
            Map<String, Object> v = new LinkedHashMap<>();
            v.put("branchUid", b.getUid());
            v.put("branchName", b.getBranchName());
            v.put("percent", n(b.getSystemPercent()));
            v.put("sales", r == null || r[1] == null ? 0L : ((Number) r[1]).longValue());
            v.put("amount", r == null || r[2] == null ? 0L : ((Number) r[2]).longValue());
            out.add(v);
        }
        out.sort((a, b) -> Long.compare((Long) b.get("amount"), (Long) a.get("amount")));
        return new Response<>(out);
    }

    /**
     * Main office sets a branch's %. Every split of that branch with room for
     * it moves at once; the rest wait for the CEO to lower their other parts.
     */
    @Transactional
    public Response<Map<String, Object>> set(String branchUid, Integer percent) {
        if (percent == null || percent < 0 || percent > 50)
            return new Response<>("Asilimia ya Mfumo iwe kati ya 0 na 50");
        Optional<Branch> ob = branchRepository.findById(branchUid);
        if (ob.isEmpty())
            return new Response<>("Tawi halipo");
        Branch b = ob.get();
        b.setSystemPercent(percent == 0 ? null : percent);
        branchRepository.save(b);
        int moved = 0, behind = 0;
        for (Commission c : commissionRepository.findAllOfBranch(branchUid)) {
            int others = othersOf(c);
            if (others + percent <= 100) {
                c.setSystemPercent(percent == 0 ? null : percent);
                c.setTotalPercent(others + percent);
                commissionRepository.save(c);
                moved++;
            } else {
                behind++;
            }
        }
        String who;
        try { who = LoggerUser.getEmail(); } catch (RuntimeException e) { who = "system"; }
        log.info("{} set Mfumo of {} to {}% ({} splits moved, {} need a new split)", who, b.getBranchName(), percent, moved, behind);
        Map<String, Object> v = new LinkedHashMap<>();
        v.put("percent", percent);
        v.put("moved", moved);
        v.put("needResplit", behind);
        return new Response<>(v);
    }
}
