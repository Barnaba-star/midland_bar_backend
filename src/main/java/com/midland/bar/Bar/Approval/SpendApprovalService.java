package com.midland.bar.Bar.Approval;

import com.midland.bar.Bar.Dto.PayStockAndPurchaseDTO;
import com.midland.bar.Bar.Dto.SpendDTO;
import com.midland.bar.Bar.Model.IncomeExpenses;
import com.midland.bar.Bar.Model.StockAndPurchase;
import com.midland.bar.Bar.Push.PushService;
import com.midland.bar.Bar.Repository.IncomeExpensesRepository;
import com.midland.bar.Bar.Repository.StockAndPurchaseRepository;
import com.midland.bar.Bar.Service.BarService;
import com.midland.bar.Config.Security.LoggerUser;
import com.midland.bar.Uaa.Model.User;
import com.midland.bar.Utils.Responses.Response;
import com.midland.bar.Utils.Responses.ResponseList;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

/**
 * Tumia / Lipa Manunuzi waiting for the CEO (owner, 2026-12-07): the cashier
 * or accountant asks, the CEO's phone rings, and only the CEO's approval
 * takes the money out of the pot.
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class SpendApprovalService {

    private final SpendRequestRepository repository;
    private final IncomeExpensesRepository incomeExpensesRepository;
    private final StockAndPurchaseRepository stockAndPurchaseRepository;
    private final BarService barService;
    private final PushService pushService;

    private static final Set<String> METHODS = Set.of("cash", "mpesa", "tigopesa", "airtelmoney", "halopesa", "bank");

    private static String branch() {
        return LoggerUser.getBranchUIDOrMain();
    }

    /** What is already asked for and not yet decided, from one pot / purchase. */
    private int pendingOn(String targetUid) {
        return repository.findPending(branch()).stream()
                .filter(r -> targetUid.equals(r.getTargetUid()))
                .mapToInt(r -> r.getAmount() == null ? 0 : r.getAmount()).sum();
    }

    /** {kind: SPEND|PURCHASE, uid, amount, description, method, weekDate?} */
    @Transactional
    public Response<SpendRequest> request(Map<String, Object> body) {
        if (body == null)
            return new Response<>("Weka taarifa za malipo");
        String kind = String.valueOf(body.getOrDefault("kind", "")).toUpperCase();
        String uid = body.get("uid") == null ? null : body.get("uid").toString();
        int amount;
        try {
            amount = Integer.parseInt(String.valueOf(body.get("amount")).trim());
        } catch (Exception e) {
            amount = 0;
        }
        String description = body.get("description") == null ? "" : body.get("description").toString().trim();
        String method = body.get("method") == null ? "cash" : body.get("method").toString().trim().toLowerCase();
        if (!METHODS.contains(method))
            method = "cash";
        if (uid == null || uid.isBlank())
            return new Response<>("Chagua unacholipia");
        if (amount <= 0)
            return new Response<>("Weka kiasi");
        if (description.isEmpty())
            return new Response<>("Andika maelezo ya matumizi");
        if (description.length() > 500)
            description = description.substring(0, 500);

        SpendRequest r = new SpendRequest();
        r.setTargetUid(uid);
        r.setAmount(amount);
        r.setDescription(description);
        r.setMethod(method);
        String b = branch();
        if (SpendRequest.SPEND.equals(kind)) {
            IncomeExpenses pot = incomeExpensesRepository.findById(uid).filter(p -> b.equals(p.getBranchUid())).orElse(null);
            if (pot == null)
                return new Response<>("Fungu halipo");
            BigDecimal income = pot.getIncome() == null ? BigDecimal.ZERO : pot.getIncome();
            BigDecimal spent = pot.getExpenses() == null ? BigDecimal.ZERO : pot.getExpenses();
            long left = income.subtract(spent).longValue() - pendingOn(uid);
            if (amount > left)
                return new Response<>("Kiasi kimezidi kilichopo (Tsh " + Math.max(0, left) + " baada ya maombi yanayosubiri)");
            r.setTargetName(pot.getName());
            r.setWeekDate(pot.getWeekStartDate());
        } else if (SpendRequest.PURCHASE.equals(kind)) {
            StockAndPurchase sp = stockAndPurchaseRepository.findById(uid).filter(p -> b.equals(p.getBranchUid())).orElse(null);
            if (sp == null)
                return new Response<>("Manunuzi hayapo");
            int left = (sp.getRemainingAmount() == null ? 0 : sp.getRemainingAmount()) - pendingOn(uid);
            if (amount > left)
                return new Response<>("Kiasi kimezidi kilichobaki (Tsh " + Math.max(0, left) + " baada ya maombi yanayosubiri)");
            r.setTargetName(sp.getBarService() == null ? "Manunuzi" : sp.getBarService().getServiceName());
            Object wd = body.get("weekDate");
            r.setWeekDate(wd == null || wd.toString().isBlank() ? sp.getWeekDate() : LocalDate.parse(wd.toString().substring(0, 10)));
        } else {
            return new Response<>("Aina ya malipo haijulikani");
        }
        r.setKind(kind);
        User me = LoggerUser.getUser();
        r.setRequestedByEmail(LoggerUser.getEmail());
        r.setRequestedByName(SpendApproval.nameOf(me));
        SpendRequest saved = repository.save(r);
        log.info("{} asked the CEO to pay Tsh {} from {} ({})", r.getRequestedByEmail(), amount, r.getTargetName(), kind);
        pushService.ringApprovers(b, "s" + saved.getUid(), "MALIPO YANASUBIRI IDHINI YAKO!",
                r.getRequestedByName() + " anaomba Tsh " + String.format("%,d", amount) + " - " + r.getTargetName() + ": " + description);
        return new Response<>(saved);
    }

    /** Waiting ones first, then those decided in the last 7 days. */
    public ResponseList<SpendRequest> list() {
        return new ResponseList<>(repository.findRecent(branch(), LocalDateTime.now().minusDays(7)));
    }

    @Transactional
    public Response<SpendRequest> approve(String uid, Map<String, Object> body) {
        if (!SpendApproval.isApprover())
            return new Response<>("Ni CEO tu anayeidhinisha malipo");
        SpendRequest r = repository.findForUpdate(uid, branch()).orElse(null);
        if (r == null)
            return new Response<>("Ombi halipo");
        if (!SpendRequest.PENDING.equals(r.getStatus()))
            return new Response<>("Ombi hili limeshaamuliwa");
        String approver = SpendApproval.nameOf(LoggerUser.getUser());
        var who = new SpendApproval.Approved(r.getRequestedByEmail(), r.getRequestedByName(), approver);
        Response<?> done;
        if (SpendRequest.SPEND.equals(r.getKind())) {
            SpendDTO dto = new SpendDTO();
            dto.setUid(r.getTargetUid());
            dto.setAmount(r.getAmount());
            dto.setDescription(r.getDescription());
            dto.setMethod(r.getMethod());
            done = SpendApproval.run(who, () -> barService.addSpend(dto));
        } else {
            PayStockAndPurchaseDTO dto = new PayStockAndPurchaseDTO();
            dto.setUid(r.getTargetUid());
            dto.setAmount(r.getAmount());
            dto.setWeekDate(r.getWeekDate());
            dto.setDescription(r.getDescription());
            dto.setMethod(r.getMethod());
            done = SpendApproval.run(who, () -> barService.payStockAndPurchase(dto));
        }
        if (done == null || done.getData() == null)
            return new Response<>(done == null || done.getMessage() == null ? "Malipo hayakufanyika" : done.getMessage());
        r.setStatus(SpendRequest.APPROVED);
        r.setDecidedByName(approver);
        r.setDecidedAt(LocalDateTime.now());
        r.setDecisionNote(note(body));
        log.info("{} approved Tsh {} from {} asked by {}", approver, r.getAmount(), r.getTargetName(), r.getRequestedByName());
        return new Response<>(repository.save(r));
    }

    @Transactional
    public Response<SpendRequest> reject(String uid, Map<String, Object> body) {
        if (!SpendApproval.isApprover())
            return new Response<>("Ni CEO tu anayeidhinisha malipo");
        SpendRequest r = repository.findForUpdate(uid, branch()).orElse(null);
        if (r == null)
            return new Response<>("Ombi halipo");
        if (!SpendRequest.PENDING.equals(r.getStatus()))
            return new Response<>("Ombi hili limeshaamuliwa");
        r.setStatus(SpendRequest.REJECTED);
        r.setDecidedByName(SpendApproval.nameOf(LoggerUser.getUser()));
        r.setDecidedAt(LocalDateTime.now());
        r.setDecisionNote(note(body));
        log.info("{} rejected Tsh {} from {} asked by {}", r.getDecidedByName(), r.getAmount(), r.getTargetName(), r.getRequestedByName());
        return new Response<>(repository.save(r));
    }

    private static String note(Map<String, Object> body) {
        Object n = body == null ? null : body.get("note");
        if (n == null || n.toString().isBlank())
            return null;
        String s = n.toString().trim();
        return s.length() > 300 ? s.substring(0, 300) : s;
    }
}
