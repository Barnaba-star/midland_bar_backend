package com.midland.bar.Bar;

import com.midland.bar.Bar.Model.Commission;
import com.midland.bar.Bar.Repository.BarReportsRepository;
import com.midland.bar.Bar.Repository.CommissionRepository;
import com.midland.bar.Setting.Mfumo.MfumoService;
import com.midland.bar.Setting.Repository.BranchRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.*;

/** Mfumo (owner, 2026-12-10): a branch's % moves every split with room, never pushes one past 100. Rolled back. */
@SpringBootTest
@Transactional
class MfumoTest {

    @Autowired MfumoService mfumo;
    @Autowired BranchRepository branches;
    @Autowired CommissionRepository commissions;
    @Autowired BarReportsRepository reports;

    @Test
    void setMovesSplitsWithRoomOnly() {
        var b = commissions.findAll().stream().map(Commission::getBranchUid).filter(x -> x != null).findFirst();
        if (b.isEmpty()) return;
        String uid = b.get();
        var res = mfumo.set(uid, 3);
        assertNotNull(res.getData(), String.valueOf(res.getMessage()));
        assertEquals(3, branches.findById(uid).orElseThrow().getSystemPercent());
        for (Commission c : commissions.findAllOfBranch(uid)) {
            int t = c.getTotalPercent() == null ? 0 : c.getTotalPercent();
            assertTrue(t <= 100, "split over 100: " + t);
        }
        System.out.println("Mfumo set: " + res.getData());
        assertNull(mfumo.set(uid, 60).getData());
        reports.systemByBranch(LocalDate.now().minusYears(1), LocalDate.now());
    }
}
