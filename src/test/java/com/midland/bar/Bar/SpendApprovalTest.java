package com.midland.bar.Bar;

import com.midland.bar.Bar.Approval.SpendApproval;
import com.midland.bar.Bar.Approval.SpendApprovalService;
import com.midland.bar.Bar.Approval.SpendRequest;
import com.midland.bar.Bar.Dto.SpendDTO;
import com.midland.bar.Bar.Model.IncomeExpenses;
import com.midland.bar.Bar.Repository.IncomeExpensesRepository;
import com.midland.bar.Bar.Service.BarService;
import com.midland.bar.Uaa.Model.User;
import com.midland.bar.Uaa.Repository.UserRepository;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Tumia below the CEO: a request; the money goes out only when the CEO approves (owner, 2026-12-07). */
@SpringBootTest
@org.junit.jupiter.api.Tag("local")
@Transactional
class SpendApprovalTest {

    @Autowired UserRepository userRepository;
    @Autowired SpendApprovalService service;
    @Autowired BarService barService;
    @Autowired IncomeExpensesRepository potRepository;

    private void signIn(User u) {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(u, null, List.of()));
    }

    @Test
    void aCashierAsksAndOnlyTheCeoApprovalTakesTheMoneyOut() {
        User root = userRepository.findByUsernameForAuthentication("root@root.com");
        signIn(root);
        String branch = com.midland.bar.Config.Security.LoggerUser.getBranchUIDOrMain();
        User cashier = userRepository.findAll().stream()
                .filter(u -> u.getBranch() != null && branch.equals(u.getBranch().getUid()) && !Boolean.TRUE.equals(u.getIsRoot()))
                .filter(u -> u.getRoles() == null || u.getRoles().stream().noneMatch(r -> SpendApproval.APPROVERS.contains(r.getCode())))
                .findFirst().orElse(null);
        Assumptions.assumeTrue(cashier != null, "needs a non-CEO user in the local branch");
        IncomeExpenses pot = potRepository.findAll().stream().filter(p -> branch.equals(p.getBranchUid())).findFirst().orElse(null);
        Assumptions.assumeTrue(pot != null, "needs a pot in the local branch");
        pot.setIncome(BigDecimal.valueOf(100_000));
        pot.setExpenses(BigDecimal.ZERO);
        potRepository.save(pot);

        signIn(cashier);
        SpendDTO direct = new SpendDTO();
        direct.setUid(pot.getUid());
        direct.setAmount(5_000);
        direct.setDescription("Sabuni");
        assertNull(barService.addSpend(direct).getData(), "a cashier cannot pay straight away");

        SpendRequest asked = service.request(Map.of("kind", "SPEND", "uid", pot.getUid(), "amount", 30_000, "description", "Sabuni na dawa")).getData();
        assertNotNull(asked);
        assertEquals(SpendRequest.PENDING, asked.getStatus());
        assertNull(service.request(Map.of("kind", "SPEND", "uid", pot.getUid(), "amount", 80_000, "description", "Zaidi")).getData(),
                "100,000 less 30,000 already asked: 80,000 is too much");
        assertNull(service.approve(asked.getUid(), Map.of()).getData(), "the cashier cannot approve");
        assertEquals(0, potRepository.findById(pot.getUid()).orElseThrow().getExpenses().intValue(), "nothing out yet");

        signIn(root);
        SpendRequest ok = service.approve(asked.getUid(), Map.of("note", "Sawa")).getData();
        assertNotNull(ok);
        assertEquals(SpendRequest.APPROVED, ok.getStatus());
        assertEquals(30_000, potRepository.findById(pot.getUid()).orElseThrow().getExpenses().intValue(), "out on approval");
        assertNull(service.approve(asked.getUid(), Map.of()).getData(), "approved once only");

        signIn(cashier);
        SpendRequest second = service.request(Map.of("kind", "SPEND", "uid", pot.getUid(), "amount", 10_000, "description", "Maji")).getData();
        signIn(root);
        assertEquals(SpendRequest.REJECTED, service.reject(second.getUid(), Map.of("note", "Hapana")).getData().getStatus());
        assertEquals(30_000, potRepository.findById(pot.getUid()).orElseThrow().getExpenses().intValue(), "rejected: nothing out");
    }
}
