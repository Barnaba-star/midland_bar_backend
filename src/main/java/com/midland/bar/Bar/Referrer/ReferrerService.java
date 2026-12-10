package com.midland.bar.Bar.Referrer;

import com.midland.bar.Bar.Model.BarStaff;
import com.midland.bar.Bar.Model.SalesOpened;
import com.midland.bar.Bar.Repository.BarStaffRepository;
import com.midland.bar.Bar.Repository.SalesOpenedRepository;
import com.midland.bar.Bar.Service.BarService;
import com.midland.bar.Bar.Service.StaffCodeService;
import com.midland.bar.Config.Security.LoggerUser;
import com.midland.bar.Config.Security.StaffSession;
import com.midland.bar.Utils.Responses.Response;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

/**
 * Bodaboda (owner, 2026-12-07): a rider who brings a customer is registered
 * once - name as on his ID, phone - and gets a code for good (B4821). Put on
 * a bill, his code takes half of the waiter's commission on it; the cashier
 * pays him in Ripoti ya Watumishi like any staff. Any waiter can use his code.
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class ReferrerService {

    public static final String CATEGORY = "Bodaboda";

    private final BarStaffRepository barStaffRepository;
    private final SalesOpenedRepository salesOpenedRepository;
    private final StaffCodeService staffCodeService;
    private final BarService barService;
    private final AgentNoticeService agentNotice;
    private final com.midland.bar.Setting.Repository.BranchRepository branchRepository;

    private static String branch() {
        return LoggerUser.getBranchUIDOrMain();
    }

    /** 0712 345 678, +255712345678, 255712... -> 0712345678. */
    static String phone(String raw) {
        if (raw == null)
            return null;
        String d = raw.replaceAll("[^0-9]", "");
        if (d.startsWith("255") && d.length() == 12)
            d = "0" + d.substring(3);
        if (d.length() == 9)
            d = "0" + d;
        return d.matches("0[67]\\d{8}") ? d : null;
    }

    public static Map<String, Object> view(BarStaff s) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("uid", s.getUid());
        m.put("code", s.getStaffCode());
        m.put("name", ((s.getFirstName() == null ? "" : s.getFirstName()) + " " + (s.getLastName() == null ? "" : s.getLastName())).trim());
        String p = s.getPhoneNumber();
        // The waiter sees enough to tell him apart, not his whole number.
        m.put("phone", p == null || p.length() < 4 ? p : p.substring(0, 4) + "***" + p.substring(p.length() - 3));
        return m;
    }

    private Optional<BarStaff> byCode(String code) {
        String c = StaffCodeService.normalise(code);
        if (c.isEmpty())
            return Optional.empty();
        if (c.matches("\\d{4}"))
            c = "B" + c; // typed without the B
        Optional<BarStaff> here = barStaffRepository.findByStaffCode(c, branch()).filter(s -> Boolean.TRUE.equals(s.getReferrer()));
        if (here.isPresent())
            return here;
        // Registered in another branch of the same owner: same code here too (owner, 2026-12-10).
        List<BarStaff> there = barStaffRepository.findReferrersByCodeIn(c, otherBranches());
        return there.isEmpty() ? Optional.empty() : Optional.of(copyHere(there.get(0)));
    }

    /** The owner's other branches (by the CEO who works in them), this one left out. */
    private List<String> otherBranches() {
        String b = branch();
        List<String> out = new ArrayList<>();
        try {
            for (String u : branchRepository.sameOwnerBranches(b))
                if (u != null && !u.equals(b))
                    out.add(u);
        } catch (Exception e) {
            log.warn("Owner's branches not found: {}", e.getMessage());
        }
        return out.isEmpty() ? List.of("-") : out;
    }

    /** The agent of a sibling branch, now also in this one: same name, phone, code and page. */
    private BarStaff copyHere(BarStaff o) {
        BarStaff s = new BarStaff();
        s.setFirstName(o.getFirstName());
        s.setLastName(o.getLastName());
        s.setPhoneNumber(o.getPhoneNumber());
        s.setIdNumber(o.getIdNumber());
        s.setReferrer(true);
        s.setBarCategory(CATEGORY);
        s.setDescription("Agent - huleta wateja");
        s.setStaffCode(o.getStaffCode());
        s.setAgentToken(agentNotice.tokenOf(o));
        BarStaff saved = barStaffRepository.save(s);
        log.info("{} added agent {} to this branch from another of the owner's", LoggerUser.getEmail(), saved.getStaffCode());
        return saved;
    }

    public Response<Map<String, Object>> find(String code) {
        return byCode(code).map(s -> {
            Map<String, Object> v = view(s);
            // His page, to WhatsApp him whenever he is looked up (owner, 2026-12-10).
            v.put("link", agentNotice.linkOf(s));
            return new Response<>(v);
        }).orElseGet(() -> new Response<>("Hakuna agent mwenye code hiyo"));
    }

    /** {name, phone, idNumber?}: registered once; the same phone gets his code back. */
    @Transactional
    public Response<Map<String, Object>> register(Map<String, String> body) {
        String name = body == null || body.get("name") == null ? "" : body.get("name").trim().replaceAll("\\s+", " ");
        String phone = phone(body == null ? null : body.get("phone"));
        String id = body == null || body.get("idNumber") == null ? null : body.get("idNumber").trim();
        if (name.length() < 3 || !name.contains(" "))
            return new Response<>("Andika majina mawili kama yalivyo kwenye kitambulisho");
        if (phone == null)
            return new Response<>("Namba ya simu si sahihi (mfano 0712345678)");
        if (id != null && id.length() > 40)
            id = id.substring(0, 40);
        List<BarStaff> same = barStaffRepository.findReferrersByPhone(phone, branch());
        if (same.isEmpty()) {
            // Already an agent in another branch of the same owner: one code everywhere (owner, 2026-12-10).
            List<BarStaff> there = barStaffRepository.findReferrersByPhoneIn(phone, otherBranches());
            if (!there.isEmpty())
                same = List.of(copyHere(there.get(0)));
        }
        if (!same.isEmpty()) {
            // Registered before without an ID: the one typed now is kept (owner, 2026-12-10).
            BarStaff had = same.get(0);
            if ((had.getIdNumber() == null || had.getIdNumber().isBlank()) && id != null && id.length() >= 5) {
                for (BarStaff copy : barStaffRepository.findByAgentToken(had.getAgentToken() == null ? "-" : had.getAgentToken())) {
                    copy.setIdNumber(id);
                    barStaffRepository.save(copy);
                }
                had.setIdNumber(id);
                barStaffRepository.save(had);
            }
            Map<String, Object> v = view(same.get(0));
            v.put("existing", true);
            v.put("link", agentNotice.linkOf(same.get(0)));
            v.put("fullPhone", same.get(0).getPhoneNumber());
            return new Response<>(v);
        }
        // His ID number shows he is genuine (owner, 2026-12-10): needed for a new agent.
        if (id == null || id.length() < 5)
            return new Response<>("Andika namba ya kitambulisho chake (NIDA, kura au leseni)");
        BarStaff s = new BarStaff();
        int cut = name.indexOf(' ');
        s.setFirstName(name.substring(0, cut));
        s.setLastName(name.substring(cut + 1));
        s.setPhoneNumber(phone);
        s.setIdNumber(id);
        s.setReferrer(true);
        s.setBarCategory(CATEGORY);
        s.setDescription("Agent - huleta wateja");
        s.setStaffCode(staffCodeService.nextReferrerCode());
        BarStaff saved = barStaffRepository.save(s);
        log.info("{} registered bodaboda {} ({})", LoggerUser.getEmail(), saved.getStaffCode(), name);
        agentNotice.welcome(saved);
        Map<String, Object> v = view(saved);
        v.put("existing", false);
        // So the waiter can WhatsApp him his page straight away (owner, 2026-12-09).
        v.put("link", agentNotice.linkOf(saved));
        v.put("fullPhone", saved.getPhoneNumber());
        return new Response<>(v);
    }

    /**
     * His code on a bill, once: open (unpaid) and the waiter's own when signed
     * in with code + PIN. Lines already on it are split too.
     */
    @Transactional
    public Response<SalesOpened> attach(String billUid, String code) {
        SalesOpened bill = salesOpenedRepository.findForUpdate(billUid, branch()).orElse(null);
        if (bill == null)
            return new Response<>("Bill haipo");
        if (StaffSession.active() && !Objects.equals(StaffSession.staffUid(), bill.getStaffUid()))
            return new Response<>("Si bill yako");
        if (!"PENDING".equals(bill.getPaymentStatus()) || "CANCELLED".equals(bill.getStatus()))
            return new Response<>("Bill " + bill.getSalesCode() + " imeshalipwa");
        if (bill.getReferrerUid() != null)
            return new Response<>("Bill hii tayari ina code ya " + bill.getReferrerName() + " (" + bill.getReferrerCode() + ")");
        BarStaff rider = byCode(code).orElse(null);
        if (rider == null)
            return new Response<>("Hakuna agent mwenye code hiyo");
        bill.setReferrerUid(rider.getUid());
        bill.setReferrerCode(rider.getStaffCode());
        bill.setReferrerName(view(rider).get("name").toString());
        bill.update();
        SalesOpened saved = salesOpenedRepository.save(bill);
        barService.applyReferrer(saved);
        agentNotice.onBill(saved, rider);
        log.info("{} put bodaboda {} on bill {}", LoggerUser.getEmail(), rider.getStaffCode(), bill.getSalesCode());
        return new Response<>(saved);
    }

    /** His page's link and full phone, for the accountant to send by WhatsApp (owner, 2026-12-09). */
    public Response<Map<String, Object>> link(String uid) {
        return barStaffRepository.findById(uid)
                .filter(s -> Boolean.TRUE.equals(s.getReferrer()) && branch().equals(s.getBranchUid()))
                .map(s -> {
                    Map<String, Object> v = view(s);
                    v.put("link", agentNotice.linkOf(s));
                    v.put("fullPhone", s.getPhoneNumber());
                    return new Response<>(v);
                })
                .orElseGet(() -> new Response<>("Agent huyu hayupo"));
    }

    /** Manager's list of every bodaboda of the branch, codes and phones in full. */
    public Response<List<Map<String, Object>>> list() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (BarStaff s : barStaffRepository.findReferrers(branch())) {
            Map<String, Object> v = view(s);
            v.put("phone", s.getPhoneNumber());
            v.put("idNumber", s.getIdNumber());
            out.add(v);
        }
        return new Response<>(out);
    }
}
