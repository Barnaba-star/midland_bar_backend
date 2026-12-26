package com.midland.bar.Bar.Service;

import com.midland.bar.Bar.Dto.StaffBillDTO;
import com.midland.bar.Bar.Dto.StaffSellUnlockDTO;
import com.midland.bar.Bar.Repository.BillPaymentRepository;
import com.midland.bar.Uaa.Model.User;
import com.midland.bar.Uaa.Repository.UserRepository;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import com.midland.bar.Bar.Model.BarStaff;
import com.midland.bar.Bar.Model.SalesOpened;
import com.midland.bar.Bar.Repository.BarStaffRepository;
import com.midland.bar.Bar.Repository.SalesOpenedRepository;
import com.midland.bar.Config.Security.LoggerUser;
import com.midland.bar.Utils.Responses.Response;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Staff Sell: a staff member types their code and gets their own open bills,
 * or opens one - its code taken from theirs (K1-1, K1-2...). From there the bill is sold on, viewed and paid through the
 * same calls as the Sales page - only whose bill it is differs.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class StaffSellService {

    /** Selling and paying out need the login's shift open. */
    private final com.midland.bar.Bar.Area.AreaService areaService;
    private final BarStaffRepository barStaffRepository;
    private final SalesOpenedRepository salesOpenedRepository;
    private final BillPaymentRepository billPaymentRepository;
    private final UserRepository userRepository;
    private final BCryptPasswordEncoder passwordEncoder;
    private final StaffOrderService staffOrderService;
    private final com.midland.bar.Bar.Repository.BarSalesRepository barSalesRepository;
    private final BillPaymentService billPaymentService;
    /** For a shortage recorded with the handover; looked up late to keep the services' wiring simple. */
    private final org.springframework.beans.factory.ObjectProvider<BarService> barServiceProvider;
    private final LoyaltyService loyaltyService;
    private final com.midland.bar.Bar.Repository.StaffOrderRepository staffOrderRepository;
    private final StaffCodeService staffCodeService;
    private final org.springframework.beans.factory.ObjectProvider<com.midland.bar.Bar.Referrer.ReferrerService> referrerProvider;
    private final org.springframework.beans.factory.ObjectProvider<com.midland.bar.Bar.Table.BarTableService> tableServiceProvider;

    /** Roles whose login may take the screen back from Staff Sell to POS. */
    private static final Set<String> UNLOCK_ROLES = Set.of("ROOT", "STAFF", "DIRECTOR", "CEO", "MANAGER");
    private static final int MAX_TRIES = 5;
    private static final long LOCK_SECONDS = 60;

    /** Wrong unlock attempts per branch: [count, locked-until epoch second]. Memory only - a restart clears it. */
    private final Map<String, long[]> unlockFails = new ConcurrentHashMap<>();

    /** Who the code belongs to, and their unpaid bills. */
    public Response<Map<String, Object>> findByCode(String code) {
        com.midland.bar.Config.Security.StaffSession.requireOwnCode(code);
        Optional<BarStaff> staff = byCode(code);
        if (staff.isEmpty())
            return new Response<>("No staff member has that code");
        Map<String, Object> out = new LinkedHashMap<>();
        // Off zamu: their bills stay out of sight until "Naanza zamu" (owner, 2026-12-07).
        boolean onDuty = Boolean.TRUE.equals(staff.get().getOnDuty());
        List<SalesOpened> bills = onDuty
                ? salesOpenedRepository.findOpenBillsByStaff(staff.get().getUid(), LoggerUser.getBranchUIDOrMain())
                : List.of();
        out.put("offDuty", !onDuty);
        out.put("staff", summary(staff.get()));
        out.put("bills", bills);
        // Sent for handover and not yet received: the screens show the bills read-only.
        out.put("handoverSent", bills.stream().anyMatch(b -> b.getHandoverSentAt() != null));
        // Written but not yet on the bill (waiting on the supervisor), and ones turned back.
        out.put("orders", staffOrderService.shownOn(bills.stream().map(SalesOpened::getUid).toList()));
        return new Response<>(out);
    }

    /**
     * A new bill for the staff member. Its code is theirs plus the lowest
     * number no unpaid bill is holding - K1-1, then K1-2 while K1-1 is open,
     * and K1-1 again once it is paid.
     */
    public Response<SalesOpened> openBill(StaffBillDTO dto) {
        com.midland.bar.Config.Security.StaffSession.requireOwnCode(dto == null ? null : dto.getStaffCode());
        // Opened offline: the device's uid for it (its orders point there). Sent twice, the same bill.
        if (dto.getClientUid() != null) {
            Optional<SalesOpened> existing = salesOpenedRepository.findById(dto.getClientUid());
            if (existing.isPresent())
                return new Response<>((SalesOpened) org.hibernate.Hibernate.unproxy(existing.get()));
        }
        Optional<BarStaff> staff = byCode(dto.getStaffCode());
        if (staff.isEmpty())
            return new Response<>("No staff member has that code");
        // A bill opens only on zamu (owner, 2026-12-07).
        if (!Boolean.TRUE.equals(staff.get().getOnDuty()))
            return new Response<>("Anza zamu kwanza - bonyeza Naanza zamu");
        staffOrderService.requireNoHandoverSent(staff.get().getUid());
        // A bodaboda brought the customer: his code must be right before the bill opens.
        String rider = dto.getReferrerCode() == null || dto.getReferrerCode().isBlank() ? null : dto.getReferrerCode().trim();
        if (rider != null) {
            Response<Map<String, Object>> found = referrerProvider.getObject().find(rider);
            if (found.getData() == null)
                return new Response<>(found.getMessage());
        }

        // The staff code is the staff member's secret: bills carry their
        // initials instead (Juma Mussa → JM-1, JM-2).
        String prefix = billPrefix(staff.get()) + "-";
        Set<String> held = new HashSet<>(salesOpenedRepository.findOpenBillCodes(LoggerUser.getBranchUIDOrMain()));
        int n = 1;
        while (held.contains(prefix + n))
            n++;

        SalesOpened bill = new SalesOpened();
        if (dto.getClientUid() != null)
            bill.setUid(dto.getClientUid());
        bill.setCreatedAt(com.midland.bar.Utils.Offline.OfflineContext.today());
        bill.setSalesCode(prefix + n);
        bill.setStaffUid(staff.get().getUid());
        bill.setStaffName(fullName(staff.get()));
        bill.setStaffCode(staff.get().getStaffCode());
        // Asked on the screen, else the area the waiter serves (owner, 2026-12-03).
        String area = dto.getAreaUid() != null && !dto.getAreaUid().isBlank() ? dto.getAreaUid() : staff.get().getAreaUid();
        try {
            areaService.placeBill(bill, area);
        } catch (com.midland.bar.Utils.Exceptions.BusinessException e) {
            if (dto.getAreaUid() != null && !dto.getAreaUid().isBlank())
                throw e;
            areaService.placeBill(bill, null); // their area was removed: Kawaida
        }
        SalesOpened saved = salesOpenedRepository.save(bill);
        if (rider != null) {
            Response<SalesOpened> withRider = referrerProvider.getObject().attach(saved.getUid(), rider);
            if (withRider.getData() != null)
                saved = withRider.getData();
        }
        log.info("{} opened bill {} for staff {}", LoggerUser.getEmail(), saved.getSalesCode(), staff.get().getUid());
        return new Response<>(saved);
    }

    /**
     * What a staff member has to hand over, by payment method. Unpaid bills
     * count as cash unless noted "paid by phone" (then under that method);
     * bills the cashier already took are listed by how they were paid, from
     * the start of the branch's open shift (or today, with none open).
     */
    public Response<Map<String, Object>> handover(String code) {
        com.midland.bar.Config.Security.StaffSession.requireOwnCode(code);
        Optional<BarStaff> staff = byCode(code);
        if (staff.isEmpty())
            return new Response<>("No staff member has that code");
        String branchUID = LoggerUser.getBranchUIDOrMain();

        Map<String, long[]> openByMethod = new LinkedHashMap<>();
        openByMethod.put("cash", new long[2]);
        List<Map<String, Object>> openBills = new ArrayList<>();
        long openTotal = 0;
        LocalDateTime sentAt = null;
        List<SalesOpened> open = salesOpenedRepository.findOpenBillsByStaff(staff.get().getUid(), branchUID);
        Map<String, Long> totals = billTotals(open);
        Map<String, Long> offers = loyaltyService.autoOffers(open, totals);
        for (SalesOpened b : open) {
            // What paying will charge - the lines, not the stored figure.
            long total = totals.getOrDefault(b.getUid(), 0L);
            // An empty bill has nothing to hand over - left off the summary.
            if (total <= 0)
                continue;
            // The customer's offer comes off by itself: the staff member hands in the rest.
            long off = offers.getOrDefault(b.getUid(), 0L);
            long amount = total - off > 0 ? total - off : off;
            String method = total - off > 0 ? handoverMethod(b) : "ofa";
            if (b.getHandoverSentAt() != null && (sentAt == null || b.getHandoverSentAt().isAfter(sentAt)))
                sentAt = b.getHandoverSentAt();
            long[] m = openByMethod.computeIfAbsent(method, k -> new long[2]);
            m[0] += amount;
            m[1]++;
            openTotal += amount;
            Map<String, Object> line = new LinkedHashMap<>();
            line.put("uid", b.getUid());
            line.put("salesCode", b.getSalesCode());
            line.put("amount", amount);
            line.put("method", method);
            line.put("payer", b.getPaymentNotePayer());
            line.put("customerUid", b.getPaymentNoteCustomerUid());
            line.put("total", total);
            line.put("offer", off);
            if (off > 0)
                line.put("payer", b.getLoyaltyCustomerName());
            line.put("sentAt", b.getHandoverSentAt());
            openBills.add(line);
        }

        LocalDateTime since = WorkShiftService.staffDayStart();
        Map<String, long[]> paidByMethod = new LinkedHashMap<>();
        long paidTotal = 0;
        for (Object[] r : billPaymentRepository.paidByStaffSince(branchUID, staff.get().getUid(), since)) {
            String method = r[0] == null ? "other" : ((String) r[0]).toLowerCase();
            long[] m = paidByMethod.computeIfAbsent(method, k -> new long[2]);
            m[0] += ((Number) r[1]).longValue();
            m[1] += ((Number) r[2]).longValue();
            paidTotal += ((Number) r[1]).longValue();
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("staff", summary(staff.get()));
        out.put("since", since);
        out.put("sentAt", sentAt);
        out.put("open", Map.of("byMethod", methodRows(openByMethod), "total", openTotal, "bills", openBills));
        out.put("paid", Map.of("byMethod", methodRows(paidByMethod), "total", paidTotal));
        return new Response<>(out);
    }

    /** First letters of the first and last name - never the staff code. */
    static String billPrefix(BarStaff staff) {
        StringBuilder b = new StringBuilder();
        for (String part : new String[]{staff.getFirstName(), staff.getLastName()}) {
            if (part == null)
                continue;
            String letters = part.replaceAll("[^\\p{L}]", "");
            if (!letters.isEmpty())
                b.append(Character.toUpperCase(letters.charAt(0)));
        }
        return b.length() == 0 ? "B" : b.toString();
    }

    /** What paying each bill will charge, in one query. */
    private Map<String, Long> billTotals(List<SalesOpened> bills) {
        Map<String, Long> out = new java.util.HashMap<>();
        if (bills.isEmpty())
            return out;
        for (Object[] r : barSalesRepository.billTotals(bills.stream().map(SalesOpened::getUid).toList()))
            out.put((String) r[0], ((Number) r[1]).longValue());
        return out;
    }

    /** Where an unpaid bill counts at handover: the method of its "paid by phone" note, else cash. */
    private static String handoverMethod(SalesOpened bill) {
        String note = bill.getPaymentNoteMethod();
        return note == null || note.isBlank() ? "cash" : note.trim().toLowerCase();
    }

    /** The staff member is ready to hand over: their unpaid bills are marked for the cashier. */
    public Response<Integer> sendHandover(String code) {
        com.midland.bar.Config.Security.StaffSession.requireOwnCode(code);
        Optional<BarStaff> staff = byCode(code);
        if (staff.isEmpty())
            return new Response<>("No staff member has that code");
        List<SalesOpened> bills = salesOpenedRepository.findOpenBillsByStaff(staff.get().getUid(), LoggerUser.getBranchUIDOrMain())
                .stream().filter(b -> barSalesRepository.billTotal(b.getUid()) > 0).toList();
        if (bills.isEmpty())
            return new Response<>("You have no bills to hand over");
        LocalDateTime now = LocalDateTime.now();
        bills.forEach(b -> b.setHandoverSentAt(now));
        salesOpenedRepository.saveAll(bills);
        // Handed over: the empty bills go, so Chagua bill is left clean (owner, 2026-12-07).
        dropEmptyBills(staff.get().getUid());
        log.info("{} sent {} bill(s) of staff {} for handover", LoggerUser.getEmail(), bills.size(), staff.get().getUid());
        return new Response<>(bills.size());
    }

    /**
     * Sent too soon ("one more round for table 4"): the staff member takes the
     * handover back. Every unpaid bill of theirs loses its sent mark, so they
     * can sell on it again, and sends again when ready.
     */
    public Response<Integer> recallHandover(String code) {
        com.midland.bar.Config.Security.StaffSession.requireOwnCode(code);
        Optional<BarStaff> staff = byCode(code);
        if (staff.isEmpty())
            return new Response<>("No staff member has that code");
        List<SalesOpened> bills = salesOpenedRepository.findOpenBillsByStaff(staff.get().getUid(), LoggerUser.getBranchUIDOrMain())
                .stream().filter(b -> b.getHandoverSentAt() != null).toList();
        if (bills.isEmpty())
            return new Response<>("Nothing was sent for handover");
        bills.forEach(b -> b.setHandoverSentAt(null));
        salesOpenedRepository.saveAll(bills);
        log.info("{} recalled the handover of staff {} ({} bill(s))", LoggerUser.getEmail(), staff.get().getUid(), bills.size());
        return new Response<>(bills.size());
    }

    /**
     * The cashier took one method's money at handover: every bill of the staff
     * member in that method is paid in full by it, all or none. The bills and
     * amounts must be the ones the summary showed - a bill opened, changed or
     * paid since means the cashier looks again.
     */
    @org.springframework.transaction.annotation.Transactional
    public Response<Map<String, Object>> receiveHandover(com.midland.bar.Bar.Dto.HandoverReceiveDTO dto) {
        if (com.midland.bar.Config.Security.StaffSession.active())
            throw new com.midland.bar.Utils.Exceptions.BusinessException("Only the cashier can receive a handover");
        Optional<BarStaff> staff = byCode(dto.getStaffCode());
        if (staff.isEmpty())
            return new Response<>("No staff member has that code");
        String method = dto.getMethod().trim().toLowerCase();
        // Ofa and deni are no money in: each bill goes to the customer it was noted for.
        boolean customerMethod = DebtService.OFFER_METHOD.equals(method) || DebtService.METHOD.equals(method);
        if (!BillPaymentService.METHODS.contains(method) && !customerMethod)
            return new Response<>("Unknown payment method: " + dto.getMethod());

        Map<String, Long> now = new LinkedHashMap<>();
        Map<String, String> customerOf = new java.util.HashMap<>();
        Map<String, Long> offOf = new java.util.HashMap<>();
        Map<String, String> loyaltyOf = new java.util.HashMap<>();
        List<SalesOpened> open = salesOpenedRepository.findOpenBillsByStaff(staff.get().getUid(), LoggerUser.getBranchUIDOrMain());
        Map<String, Long> totals = billTotals(open);
        Map<String, Long> offers = loyaltyService.autoOffers(open, totals);
        for (SalesOpened b : open) {
            long total = totals.getOrDefault(b.getUid(), 0L);
            if (total <= 0)
                continue;
            // Same split as the summary: the offer off by itself, the rest in the bill's method.
            long off = offers.getOrDefault(b.getUid(), 0L);
            long rest = total - off;
            String m = rest > 0 ? handoverMethod(b) : "ofa";
            if (!method.equals(m))
                continue;
            now.put(b.getUid(), rest > 0 ? rest : off);
            customerOf.put(b.getUid(), rest > 0 ? b.getPaymentNoteCustomerUid() : b.getLoyaltyCustomerUid());
            if (rest > 0 && off > 0) {
                offOf.put(b.getUid(), off);
                loyaltyOf.put(b.getUid(), b.getLoyaltyCustomerUid());
            }
        }
        Map<String, Long> shown = new LinkedHashMap<>();
        dto.getBills().forEach(b -> shown.put(b.getUid(), b.getAmount()));
        if (!now.equals(shown))
            return new Response<>("The bills have changed since the summary was opened - refresh it and check again");

        long total = 0;
        for (Map.Entry<String, Long> e : now.entrySet()) {
            com.midland.bar.Bar.Dto.PayBillDTO pay = new com.midland.bar.Bar.Dto.PayBillDTO();
            pay.setSalesOpenedUID(e.getKey());
            com.midland.bar.Bar.Dto.PayBillDTO.Part part = new com.midland.bar.Bar.Dto.PayBillDTO.Part();
            part.setMethod(method);
            part.setAmount(e.getValue().intValue());
            if (customerMethod)
                part.setCustomerUid(customerOf.get(e.getKey()));
            List<com.midland.bar.Bar.Dto.PayBillDTO.Part> parts = new ArrayList<>(List.of(part));
            // The customer's offer comes off the bill by itself.
            if (offOf.containsKey(e.getKey())) {
                com.midland.bar.Bar.Dto.PayBillDTO.Part offer = new com.midland.bar.Bar.Dto.PayBillDTO.Part();
                offer.setMethod(DebtService.OFFER_METHOD);
                offer.setAmount(offOf.get(e.getKey()).intValue());
                offer.setCustomerUid(loyaltyOf.get(e.getKey()));
                parts.add(offer);
            }
            pay.setPayments(parts);
            Response<SalesOpened> paid = billPaymentService.payBill(pay);
            // One refused bill undoes the ones already paid here.
            if (paid.getData() == null)
                throw new com.midland.bar.Utils.Exceptions.BusinessException(paid.getMessage());
            total += e.getValue();
        }
        log.info("{} received {} {} from staff {} for {} bill(s)", LoggerUser.getEmail(), total, method, staff.get().getUid(), now.size());

        // Handed in less than the bills: the bills are paid all the same and
        // the difference is the staff member's shortage, in this method. Same
        // transaction - a refused shortage leaves the bills unpaid too.
        long shortage = 0;
        if (dto.getHandedAmount() != null && !customerMethod) {
            long handed = dto.getHandedAmount();
            if (handed < 0)
                throw new com.midland.bar.Utils.Exceptions.BusinessException("Amounts cannot be below zero");
            if (handed < total) {
                com.midland.bar.Bar.Dto.StaffLossDTO loss = new com.midland.bar.Bar.Dto.StaffLossDTO();
                loss.setStaffCode(staff.get().getStaffCode());
                loss.setExpectedAmount((int) total);
                loss.setHandedAmount((int) handed);
                loss.setNote(dto.getNote());
                loss.setMethod(method);
                Response<com.midland.bar.Bar.Model.StaffLoss> recorded = barServiceProvider.getObject().recordStaffLoss(loss);
                if (recorded.getData() == null)
                    throw new com.midland.bar.Utils.Exceptions.BusinessException(recorded.getMessage());
                shortage = total - handed;
            }
        }
        dropEmptyBills(staff.get().getUid());
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("method", method);
        out.put("bills", now.size());
        out.put("amount", total);
        out.put("shortage", shortage);
        return new Response<>(out);
    }

    /**
     * Ondoka: whoever leaves takes their empty bills with them (owner, 2026-12-26).
     * Bills with items, or an order still waiting, stay as they are.
     */
    @org.springframework.transaction.annotation.Transactional
    public Response<Integer> leave(String code) {
        com.midland.bar.Config.Security.StaffSession.requireOwnCode(code);
        Optional<BarStaff> staff = byCode(code);
        if (staff.isEmpty())
            return new Response<>("No staff member has that code");
        return new Response<>(dropEmptyBills(staff.get().getUid()));
    }

    /**
     * Cancels the staff member's open bills that have nothing on them - no line,
     * no amount, no order waiting to go on - the way "Futa" does one by one.
     * No sale or money goes with them. Their codes are free again.
     */
    private int dropEmptyBills(String staffUid) {
        List<SalesOpened> empty = salesOpenedRepository.findOpenBillsByStaff(staffUid, LoggerUser.getBranchUIDOrMain()).stream()
                .filter(b -> "PENDING".equals(b.getPaymentStatus()))
                .filter(b -> b.getBill() == null || b.getBill() <= 0)
                .filter(b -> barSalesRepository.countLines(b.getUid()) == 0)
                .filter(b -> staffOrderRepository.countUndecided(b.getUid()) == 0)
                .toList();
        if (empty.isEmpty())
            return 0;
        empty.forEach(b -> {
            b.setPaymentStatus("CANCELLED");
            b.delete();
        });
        salesOpenedRepository.saveAll(empty);
        log.info("{} cancelled {} empty bill(s) of staff {}", LoggerUser.getEmail(), empty.size(), staffUid);
        return empty.size();
    }

    private static List<Map<String, Object>> methodRows(Map<String, long[]> byMethod) {
        List<Map<String, Object>> rows = new ArrayList<>();
        byMethod.forEach((method, m) -> rows.add(Map.of("method", method, "amount", m[0], "bills", m[1])));
        return rows;
    }

    /** Hand the staff member's written orders to the supervisor - on switching staff, or Send. */
    public Response<Integer> sendOrders(String staffCode) {
        com.midland.bar.Config.Security.StaffSession.requireOwnCode(staffCode);
        Optional<BarStaff> staff = byCode(staffCode);
        if (staff.isEmpty())
            return new Response<>("No staff member has that code");
        staffOrderService.requireNoHandoverSent(staff.get().getUid());
        return staffOrderService.send(staff.get());
    }

    /**
     * Who a bill can be handed to: the branch's other active staff, by name
     * only (codes are secret), with whether they have already sent their
     * handover (they cannot take one then).
     */
    public Response<List<Map<String, Object>>> colleagues(String exceptStaffUid) {
        String branch = LoggerUser.getBranchUIDOrMain();
        String except = com.midland.bar.Config.Security.StaffSession.active()
                ? com.midland.bar.Config.Security.StaffSession.staffUid() : exceptStaffUid;
        List<Map<String, Object>> out = new ArrayList<>();
        var all = barStaffRepository.findBarStaffList(branch);
        // Only fellow waiters: never the main office (ROOT, DIRECTOR, STAFF, ADMIN).
        java.util.Set<String> mainOffice = barServiceProvider.getObject().mainOfficeStaffUids(all, branch);
        for (var s : all) {
            if (s.getUid().equals(except) || mainOffice.contains(s.getUid()))
                continue;
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("uid", s.getUid());
            String name = ((s.getFirstName() == null ? "" : s.getFirstName().trim()) + " "
                    + (s.getLastName() == null ? "" : s.getLastName().trim())).trim();
            row.put("name", name);
            row.put("handoverSent", salesOpenedRepository.handoverWaiting(s.getUid(), branch));
            out.add(row);
        }
        out.sort(java.util.Comparator.comparing(r -> ((String) r.get("name")).toUpperCase()));
        return new Response<>(out);
    }

    private Optional<BarStaff> byCode(String code) {
        String c = StaffCodeService.normalise(code);
        if (c.isEmpty())
            return Optional.empty();
        // A bodaboda's code never opens Staff Sell (owner, 2026-12-07).
        Optional<BarStaff> exact = barStaffRepository.findByStaffCode(c, LoggerUser.getBranchUIDOrMain())
                .filter(s -> !Boolean.TRUE.equals(s.getReferrer()));
        if (exact.isPresent() || !c.matches("\\d+"))
            return exact;
        // "1" and "01" are 001 - staff will not always type the zeros.
        return barStaffRepository.findByStaffCode(String.format("%03d", Integer.parseInt(c)), LoggerUser.getBranchUIDOrMain());
    }

    private static Map<String, Object> summary(BarStaff staff) {
        Map<String, Object> s = new LinkedHashMap<>();
        s.put("uid", staff.getUid());
        s.put("staffCode", staff.getStaffCode());
        s.put("name", fullName(staff));
        s.put("category", staff.getBarCategory());
        // Their picture: the wallpaper of their screen (owner, 2026-11-12).
        s.put("photo", staff.getPhoto() == null ? null : "/public/staffPhoto/" + staff.getPhoto());
        // Up to five, taking turns as the wallpaper (owner, 2026-11-12).
        s.put("photos", com.midland.bar.Bar.StaffPhoto.StaffPhotoController.urls(staff.photoList()));
        // Their area (VIP...): bills open there without asking.
        s.put("areaUid", staff.getAreaUid());
        // Zamu: on duty or off, and since when (owner, 2026-12-05).
        s.put("onDuty", Boolean.TRUE.equals(staff.getOnDuty()));
        s.put("dutyChangedAt", staff.getDutyChangedAt());
        s.put("nickname", staff.getNickname());
        s.put("instagram", staff.getInstagram());
        s.put("tiktok", staff.getTiktok());
        s.put("facebook", staff.getFacebook());
        return s;
    }

    /**
     * Naanza zamu / Namaliza zamu (owner, 2026-12-05): the waiter says they
     * are at work or gone - the customers' window (table and bill QR) shows it.
     */
    public Response<Map<String, Object>> setDuty(String code, boolean on) {
        com.midland.bar.Config.Security.StaffSession.requireOwnCode(code);
        Optional<BarStaff> found = byCode(code);
        if (found.isEmpty())
            return new Response<>("No staff member has that code");
        BarStaff staff = found.get();
        staff.setOnDuty(on);
        staff.setDutyChangedAt(java.time.LocalDateTime.now());
        staff.update();
        barStaffRepository.save(staff);
        // Namaliza zamu: empty bills do not wait for the next zamu (owner, 2026-12-07).
        if (!on)
            dropEmptyBills(staff.getUid());
        // Customers see it on their next load, not after the window's cache runs out.
        tableServiceProvider.ifAvailable(com.midland.bar.Bar.Table.BarTableService::forgetViews);
        log.info("{} {} zamu ({})", fullName(staff), on ? "started" : "ended", LoggerUser.getEmail());
        return new Response<>(summary(staff));
    }

    /**
     * Their social links (owner, 2026-12-07): a username (@juma) or a link,
     * stored as the platform's own link - never a link to anywhere else, as
     * customers tap it. Blank clears it.
     */
    public Response<Map<String, Object>> setSocial(String code, Map<String, Object> body) {
        com.midland.bar.Config.Security.StaffSession.requireOwnCode(code);
        Optional<BarStaff> found = byCode(code);
        if (found.isEmpty())
            return new Response<>("No staff member has that code");
        BarStaff staff = found.get();
        String ig, tt, fb;
        try {
            ig = socialLink(body == null ? null : body.get("instagram"), "instagram.com", "https://www.instagram.com/", "");
            tt = socialLink(body == null ? null : body.get("tiktok"), "tiktok.com", "https://www.tiktok.com/", "@");
            fb = socialLink(body == null ? null : body.get("facebook"), "facebook.com", "https://www.facebook.com/", "");
        } catch (IllegalArgumentException e) {
            return new Response<>(e.getMessage());
        }
        if (body != null && body.containsKey("nickname")) {
            String nick = body.get("nickname") == null ? "" : body.get("nickname").toString().replaceAll("[\\p{Cntrl}<>]", "").trim().replaceAll("\\s+", " ");
            if (nick.length() > 30)
                return new Response<>("Nickname isizidi herufi 30");
            staff.setNickname(nick.isEmpty() ? null : nick);
        }
        staff.setInstagram(ig);
        staff.setTiktok(tt);
        staff.setFacebook(fb);
        staff.update();
        barStaffRepository.save(staff);
        tableServiceProvider.ifAvailable(com.midland.bar.Bar.Table.BarTableService::forgetViews);
        return new Response<>(summary(staff));
    }

    private static final java.util.regex.Pattern HANDLE = java.util.regex.Pattern.compile("^[A-Za-z0-9._]{1,60}$");

    /** "@juma", "juma" or "https://instagram.com/juma" -> https://www.instagram.com/juma ; another site -> refused. */
    static String socialLink(Object raw, String host, String base, String prefix) {
        String v = raw == null ? "" : raw.toString().trim();
        if (v.isEmpty())
            return null;
        String name = String.valueOf(host.charAt(0)).toUpperCase() + host.substring(1, host.indexOf('.'));
        if (v.contains("/") || v.contains(".com")) {
            String url = v.matches("(?i)^https?://.*") ? v : "https://" + v;
            java.net.URI u;
            try {
                u = java.net.URI.create(url.replace(" ", ""));
            } catch (Exception e) {
                throw new IllegalArgumentException("Link ya " + name + " si sahihi");
            }
            String h = u.getHost() == null ? "" : u.getHost().toLowerCase();
            boolean ok = h.equals(host) || h.endsWith("." + host) || (host.equals("facebook.com") && h.equals("fb.com"));
            if (!ok || u.getPath() == null || u.getPath().replace("/", "").isEmpty())
                throw new IllegalArgumentException("Weka link ya " + name + " yenyewe (" + host + "/...)");
            String q = u.getRawQuery();
            String out = "https://" + (h.startsWith("www.") || h.startsWith("m.") || h.startsWith("vm.") ? h : "www." + h)
                    + u.getRawPath() + (q != null && host.equals("facebook.com") && q.startsWith("id=") ? "?" + q : "");
            if (out.length() > 200)
                throw new IllegalArgumentException("Link ya " + name + " ni ndefu mno");
            return out;
        }
        String handle = v.startsWith("@") ? v.substring(1) : v;
        if (!HANDLE.matcher(handle).matches())
            throw new IllegalArgumentException("Jina la " + name + " si sahihi: " + v);
        return base + prefix + handle;
    }

    public static String fullName(BarStaff staff) {
        String first = staff.getFirstName() == null ? "" : staff.getFirstName().trim();
        String last = staff.getLastName() == null ? "" : staff.getLastName().trim();
        return (first + " " + last).trim();
    }

    /**
     * Leaving Staff Sell for POS takes a manager's login, so a staff member
     * cannot wander back into POS - where the manager's rights are - by a
     * stray tap. Any active user of this branch with a managing role will do,
     * not only whoever signed in. Five wrong tries lock it for a minute.
     */
    public Response<Boolean> unlock(StaffSellUnlockDTO dto) {
        Object ok = manager(dto.getUsername(), dto.getPassword(), "Wrong username or password, or this login cannot open POS");
        if (!(ok instanceof User user))
            return new Response<>((String) ok);
        log.info("{} unlocked Staff Sell back to POS", user.getUsername());
        return new Response<>(Boolean.TRUE);
    }

    /**
     * A staff member who forgot their PIN sets a new one at the till, with a
     * manager's login as approval (same check and lock as leaving Staff Sell).
     * Clears the wrong-PIN lock too. Unknown code and bad approval answer alike,
     * so it cannot be used to find out which codes exist.
     */
    @org.springframework.transaction.annotation.Transactional
    public Response<Boolean> resetPin(com.midland.bar.Bar.Dto.StaffPinResetDTO dto) {
        String newPin = dto.getNewPin() == null ? "" : dto.getNewPin().trim();
        String problem = StaffPinRules.problem(newPin);
        if (problem != null)
            return new Response<>(problem);
        Object ok = manager(dto.getUsername(), dto.getPassword(), "Code ya mhudumu, username au neno la siri la meneja si sahihi");
        if (!(ok instanceof User user))
            return new Response<>((String) ok);
        Optional<BarStaff> found = byCode(dto.getStaffCode());
        if (found.isEmpty())
            return new Response<>("Code ya mhudumu, username au neno la siri la meneja si sahihi");
        BarStaff staff = found.get();
        // Signed in as a staff member: only their own PIN.
        com.midland.bar.Config.Security.StaffSession.requireOwnStaff(staff.getUid());
        if (passwordEncoder.matches(newPin, staff.getPinHash()))
            return new Response<>("Hii ndiyo PIN yako ya zamani - chagua nyingine");
        staff.setPinHash(passwordEncoder.encode(newPin));
        staff.setPinFailedAttempts(0);
        staff.setPinLockedUntil(null);
        barStaffRepository.save(staff);
        log.info("{} approved a new PIN for staff {} in branch {}", user.getUsername(), staff.getUid(), staff.getBranchUid());
        return new Response<>(Boolean.TRUE);
    }

    /**
     * A staff member who forgot their CODE (so the PIN path cannot find them):
     * picked by name at the till, a manager approving. The old code and PIN
     * stop working; a one-time pair comes back to show once, and at their next
     * sign-in they set their own (like a new staff member).
     */
    @org.springframework.transaction.annotation.Transactional
    public Response<Map<String, Object>> resetCode(com.midland.bar.Bar.Dto.StaffCodeResetDTO dto) {
        if (com.midland.bar.Config.Security.StaffSession.active())
            return new Response<>("Meneja ndiye anayetoa code mpya");
        Object ok = manager(dto.getUsername(), dto.getPassword(), "Username au neno la siri la meneja si sahihi");
        if (!(ok instanceof User user))
            return new Response<>((String) ok);
        Response<BarStaff> issued = barServiceProvider.getObject().resetStaffAccess(dto.getStaffUid());
        BarStaff staff = issued.getData();
        if (staff == null)
            return new Response<>(issued.getMessage() == null ? "Staff Not Found" : issued.getMessage());
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("name", fullName(staff));
        out.put("staffCode", staff.getStaffCode());
        out.put("issuedPin", staff.getIssuedPin());
        log.info("{} approved a new one-time code for staff {} at Staff Sell", user.getUsername(), staff.getUid());
        return new Response<>(out);
    }

    /**
     * The User when this is an active managing login of this branch (or root),
     * otherwise the message to show. Five wrong tries lock it for a minute.
     */
    private Object manager(String username, String password, String wrong) {
        return login(username, password, wrong, UNLOCK_ROLES);
    }

    /**
     * Mauzo ya Wahudumu by username (owner, 2026-12-05): a cashier, manager or
     * any other login of this branch has no waiter code - they type their
     * username and password and sell under their own staff row (made from the
     * account the first time, as when they sell from POS). The answer is the
     * same staff summary the code keypad gets, code included, so the app opens
     * their bills exactly as for a code.
     */
    @org.springframework.transaction.annotation.Transactional
    public Response<Map<String, Object>> signInByLogin(StaffSellUnlockDTO dto) {
        if (com.midland.bar.Config.Security.StaffSession.active())
            return new Response<>("Mhudumu aliyeingia kwa code hawezi kuingia kwa username hapa");
        Object ok = login(dto.getUsername(), dto.getPassword(), "Username au neno la siri si sahihi", null);
        if (!(ok instanceof User user))
            return new Response<>((String) ok);
        String branchUID = LoggerUser.getBranchUIDOrMain();
        List<BarStaff> linked = barStaffRepository.findByUserUid(user.getUid(), branchUID);
        BarStaff staff;
        if (!linked.isEmpty()) {
            staff = linked.get(0);
        } else {
            staff = new BarStaff();
            staff.setUserUid(user.getUid());
            staff.setFirstName(user.getFirstName() != null ? user.getFirstName() : user.getUsername());
            staff.setMiddleName(user.getMiddleName());
            staff.setLastName(user.getLastName());
            staff.setPhoneNumber(user.getPhone());
            staff.setGender(user.getGender());
            staff.setDescription("Created from login " + user.getUsername() + " on Mauzo ya Wahudumu");
            staff.setStaffCode(staffCodeService.nextCode(branchUID));
            staff = barStaffRepository.save(staff);
        }
        if (staff.getStaffCode() == null || staff.getStaffCode().isBlank()) {
            staff.setStaffCode(staffCodeService.nextCode(branchUID));
            staff = barStaffRepository.save(staff);
        }
        log.info("{} opened Mauzo ya Wahudumu by username as staff {}", user.getUsername(), staff.getUid());
        return new Response<>(summary(staff));
    }

    /** A login of this branch (roles null = any role), with the same lock after five wrong tries. */
    private Object login(String username, String password, String wrong, Set<String> roles) {
        String key = LoggerUser.getBranchUIDOrMain();
        long now = java.time.Instant.now().getEpochSecond();
        long[] fails = unlockFails.get(key);
        if (fails != null && fails[1] > now)
            return "Too many wrong tries - wait " + (fails[1] - now) + " seconds";

        User user = username == null ? null : userRepository.findByUsernameForAuthentication(username.trim());
        boolean ok = user != null && password != null
                && passwordEncoder.matches(password, user.getPassword())
                && !Boolean.TRUE.equals(user.getIsBlocked())
                && Boolean.TRUE.equals(user.getIsActive())
                && (Boolean.TRUE.equals(user.getIsRoot())
                    || (user.getBranch() != null && user.getBranch().getUid().equals(key)
                        && (roles == null || (user.getRoles() != null
                            && user.getRoles().stream().anyMatch(r -> roles.contains(r.getCode()))))));
        if (!ok) {
            long[] f = unlockFails.merge(key, new long[]{1, 0}, (a, b) -> new long[]{a[0] + 1, a[1]});
            if (f[0] >= MAX_TRIES) {
                unlockFails.put(key, new long[]{0, now + LOCK_SECONDS});
                log.warn("Staff Sell manager check locked for a minute after {} wrong tries (branch {})", MAX_TRIES, key);
            }
            // One message for every failure, so it cannot be used to find out who is a manager.
            return wrong;
        }
        unlockFails.remove(key);
        return user;
    }

    /**
     * What each staff member took on a day, by payment method, and what they
     * still hold unpaid. Bills opened on the Sales page are one more row with
     * no code, so the rows add up to the day's takings.
     */
    public Response<List<Map<String, Object>>> summary(LocalDate day) {
        String branchUID = LoggerUser.getBranchUIDOrMain();
        LocalDate d = day == null ? LocalDate.now() : day;
        Map<String, Map<String, Object>> rows = new LinkedHashMap<>();

        for (Object[] r : billPaymentRepository.takingsByStaffAndMethod(branchUID, d.atStartOfDay(), d.plusDays(1).atStartOfDay())) {
            Map<String, Object> row = row(rows, (String) r[0], (String) r[1]);
            @SuppressWarnings("unchecked")
            Map<String, Long> byMethod = (Map<String, Long>) row.get("byMethod");
            long amount = ((Number) r[3]).longValue();
            byMethod.merge(r[2] == null ? "other" : (String) r[2], amount, Long::sum);
            row.put("total", (Long) row.get("total") + amount);
            // A bill paid in two methods counts once per method here; keep the largest as a floor.
            row.put("paidBills", Math.max((Long) row.get("paidBills"), ((Number) r[4]).longValue()));
        }
        for (Object[] r : salesOpenedRepository.openBillsByStaff(branchUID)) {
            Map<String, Object> row = row(rows, (String) r[0], (String) r[1]);
            row.put("openBills", ((Number) r[2]).longValue());
            row.put("openAmount", ((Number) r[3]).longValue());
        }

        List<Map<String, Object>> out = new ArrayList<>(rows.values());
        // Staff by name, then the Sales page's own bills last.
        out.sort((a, b) -> {
            boolean sa = a.get("staffCode") != null, sb = b.get("staffCode") != null;
            if (!sa) return sb ? 1 : 0;
            if (!sb) return -1;
            return String.valueOf(a.get("staffName")).compareToIgnoreCase(String.valueOf(b.get("staffName")));
        });
        // The code only grouped the rows: it is the staff member's secret, so it is not sent.
        for (Map<String, Object> r : out)
            r.put("staff", r.remove("staffCode") != null);
        return new Response<>(out);
    }

    private static Map<String, Object> row(Map<String, Map<String, Object>> rows, String code, String name) {
        return rows.computeIfAbsent(code == null ? "" : code, k -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("staffCode", code);
            row.put("staffName", name);
            row.put("total", 0L);
            row.put("paidBills", 0L);
            row.put("byMethod", new LinkedHashMap<String, Long>());
            row.put("openBills", 0L);
            row.put("openAmount", 0L);
            return row;
        });
    }
}
