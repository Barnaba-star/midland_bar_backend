package com.midland.bar.Bar.Service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.midland.bar.Bar.Dto.PayBillDTO;
import com.midland.bar.Bar.Model.BillPayment;
import com.midland.bar.Bar.Model.DebtCustomer;
import com.midland.bar.Bar.Model.SalesOpened;
import com.midland.bar.Bar.Projection.BarProjection;
import com.midland.bar.Bar.Repository.BarSalesRepository;
import com.midland.bar.Bar.Repository.BillPaymentRepository;
import com.midland.bar.Bar.Repository.SalesOpenedRepository;
import com.midland.bar.Config.Security.LoggerUser;
import com.midland.bar.Notification.Service.NotificationService;
import com.midland.bar.Uaa.Model.User;
import com.midland.bar.Utils.Exceptions.BusinessException;
import com.midland.bar.Utils.Responses.Response;
import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.*;

/** Paying bills, and the receipt that follows. */
@Service
@RequiredArgsConstructor
@Slf4j
public class BillPaymentService {
    private final com.midland.bar.Utils.MoneyLock moneyLock;

    /** Selling and paying out need the login's shift open. */
    private final WorkShiftService workShiftService;
    /** The ways a bill can be paid. Stored lower-case, as the till has always sent them. */
    public static final Set<String> METHODS = Set.of("cash", "mpesa", "tigopesa", "airtelmoney", "halopesa", "bank");

    private static final ObjectMapper JSON = new ObjectMapper();

    private final SalesOpenedRepository salesOpenedRepository;
    private final com.midland.bar.Bar.Table.BillQrService billQrService;
    private final BarSalesRepository barSalesRepository;
    private final BillPaymentRepository billPaymentRepository;
    private final com.midland.bar.Bar.Repository.StaffOrderRepository staffOrderRepository;
    private final NotificationService notificationService;
    private final com.midland.bar.Utils.Offline.OfflineOps offlineOps;
    private final com.midland.bar.Uaa.Repository.UserRepository userRepository;
    private final DebtService debtService;
    private final LoyaltyService loyaltyService;
    private final com.midland.bar.Bar.Referrer.AgentNoticeService agentNotice;
    private final BarService barService;
    private final com.midland.bar.Bar.Repository.OfferUseRepository offerUseRepository;
    private final com.midland.bar.Setting.Repository.SystemSettingRepository systemSettingRepository;
    private final com.midland.bar.Bar.Table.TableCallRepository tableCallRepository;

    /**
     * Settles a bill in one or more payments. The amount due is worked out
     * here from the bill's lines - not taken from the screen - and the
     * payments must add up to it exactly. Paying frees the bill's code.
     * A part by "deni" puts that much on a credit customer's account
     * (DebtService.charge) instead of taking money.
     */
    @Transactional
    public Response<SalesOpened> payBill(PayBillDTO dto) {
        moneyLock.hold(com.midland.bar.Config.Security.LoggerUser.getBranchUIDOrMain()); // before any row lock - see MoneyLock
        // A queued payment sent twice is applied once.
        if (offlineOps.alreadyApplied().isPresent())
            return salesOpenedRepository.findById(dto.getSalesOpenedUID())
                    .map(b -> new Response<>((SalesOpened) org.hibernate.Hibernate.unproxy(b)))
                    .orElseGet(() -> new Response<>("Open Sale Not Found"));
        workShiftService.requireOpen();
        String branchUID = Optional.ofNullable(LoggerUser.getBranchUID()).orElse("MAIN_OFFICE");
        SalesOpened bill = salesOpenedRepository.findForUpdate(dto.getSalesOpenedUID(), branchUID).orElse(null);
        if (bill == null)
            return new Response<>("Open Sale Not Found");
        if ("PAID".equals(bill.getPaymentStatus()))
            return new Response<>("Bill " + bill.getSalesCode() + " is already paid");

        // A staff order still with the supervisor is not on the bill yet; paying
        // now would leave it off the customer's total for good.
        if (staffOrderRepository.countUndecided(bill.getUid()) > 0)
            return new Response<>("Bill " + bill.getSalesCode() + " has an order waiting for the supervisor - receive or reject it first");

        int due = (int) barSalesRepository.billTotal(bill.getUid());
        if (due <= 0)
            return new Response<>("Bill " + bill.getSalesCode() + " has nothing on it to pay");

        int paid = 0;
        List<BillPayment> rows = new ArrayList<>();
        List<Map<String, Object>> breakdown = new ArrayList<>();
        // When it was paid - the device's time for a payment taken offline.
        LocalDateTime now = com.midland.bar.Utils.Offline.OfflineContext.now();
        String by = LoggerUser.getEmail();
        for (PayBillDTO.Part part : dto.getPayments()) {
            String method = part.getMethod() == null ? "" : part.getMethod().trim().toLowerCase();
            boolean credit = DebtService.METHOD.equals(method);
            boolean offer = DebtService.OFFER_METHOD.equals(method);
            if (!METHODS.contains(method) && !credit && !offer)
                return new Response<>("Unknown payment method: " + part.getMethod());
            if (credit && !DebtService.ENABLED)
                return new Response<>(DebtService.OFF_MESSAGE);
            if (offer && (part.getCustomerUid() == null || part.getCustomerUid().isBlank()))
                return new Response<>("Choose the customer the offer is for");
            // Ofa goes only to the customer who typed their PIN on this bill.
            if (offer && !part.getCustomerUid().equals(bill.getPaymentNoteCustomerUid())
                    && !part.getCustomerUid().equals(bill.getLoyaltyCustomerUid()))
                return new Response<>("The customer must type their phone and PIN on this bill to use the offer");
            if (credit && (part.getCustomerUid() == null || part.getCustomerUid().isBlank()))
                return new Response<>("Choose the customer the bill goes on credit to");
            int amount = part.getAmount();
            Integer tendered = null;
            Integer change = null;
            if ("cash".equals(method) && part.getTendered() != null) {
                if (part.getTendered() < amount)
                    return new Response<>("Cash handed over (" + part.getTendered() + ") is less than the cash amount (" + amount + ")");
                tendered = part.getTendered();
                change = tendered - amount;
            }
            BillPayment row = new BillPayment();
            row.setSalesOpened(bill);
            row.setMethod(method);
            row.setAmount(amount);
            row.setTendered(tendered);
            row.setChangeGiven(change);
            if (credit || offer) {
                row.setCustomerUid(part.getCustomerUid());
                row.setCustomerName(debtService.nameOf(part.getCustomerUid()));
            }
            row.setReceivedBy(by);
            row.setReceivedAt(now);
            rows.add(row);
            breakdown.add(Map.of("method", method, "amount", amount));
            paid += amount;
        }
        if (paid != due)
            return new Response<>("Payments add up to " + paid + " but the bill is " + due);

        // Within each customer's limit, or the whole payment is refused.
        for (BillPayment row : rows)
            if (DebtService.METHOD.equals(row.getMethod()))
                debtService.charge(bill, row.getCustomerUid(), row.getAmount(), now);
        // An offer (ofa) is no payment: the bar gives that much away - off the
        // lines and their split, within the customer's month - and no money is
        // expected for it in any cash-up.
        int offered = 0;
        for (BillPayment row : rows) {
            if (!DebtService.OFFER_METHOD.equals(row.getMethod()))
                continue;
            debtService.useOffer(bill, row.getCustomerUid(), row.getAmount(), now);
            barService.spreadOff(bill, row.getAmount(), due - offered, bill.getBranchUid(), true);
            offered += row.getAmount();
        }
        rows.removeIf(r -> DebtService.OFFER_METHOD.equals(r.getMethod()));
        billPaymentRepository.saveAll(rows);
        bill.setBill(due - offered);
        bill.setPaidAmount(paid - offered);
        bill.setPaymentStatus("PAID");
        bill.setPaymentMethod(rows.isEmpty() ? DebtService.OFFER_METHOD : rows.size() == 1 && offered == 0 ? rows.get(0).getMethod() : "split");
        bill.setPaidBy(by);
        bill.setPaidAt(now);
        try {
            bill.setPaymentBreakdown(JSON.writeValueAsString(breakdown));
        } catch (Exception e) {
            throw new BusinessException("Could not record the payment breakdown");
        }
        bill.update();
        SalesOpened saved = salesOpenedRepository.save(bill);
        // A big enough bill of a known customer counts towards their reward -
        // by what they paid, not the part the offer covered.
        loyaltyService.recordVisit(saved, due - offered, now);
        // The agent on it hears his share and what he is owed (owner, 2026-12-09).
        agentNotice.billPaid(saved);

        try {
            notificationService.notifySaleCompleted(saved);
        } catch (Exception notifyError) {
            log.warn("Failed to send sale-completed notification: {}", notifyError.getMessage());
        }
        log.info("{} took payment of {} for bill {} ({} part(s))", by, paid, bill.getSalesCode(), rows.size());
        offlineOps.claim("PAY_BILL", bill.getUid());
        return new Response<>(saved);
    }

    /** Everything a printed receipt shows, for a paid bill (or a pro-forma of an open one). */
    /**
     * Notes on an unpaid bill that the customer paid by phone or bank: the
     * method and the name the money came from (and the reference, if any),
     * so the cashier can match it at handover. It marks nothing as paid.
     * A staff member signed in with their code may note only their own bills.
     */
    @org.springframework.transaction.annotation.Transactional(noRollbackFor = BusinessException.class)
    public Response<SalesOpened> paymentNote(String billUid, com.midland.bar.Bar.Dto.PaymentNoteDTO dto) {
        String branchUID = LoggerUser.getBranchUIDOrMain();
        SalesOpened bill = salesOpenedRepository.findById(billUid)
                .filter(b -> branchUID.equals(b.getBranchUid()))
                .orElse(null);
        if (bill == null)
            return new Response<>("Open Sale Not Found");
        com.midland.bar.Config.Security.StaffSession.requireOwnBill(bill);
        if (!"PENDING".equals(bill.getPaymentStatus()))
            return new Response<>("Bill " + bill.getSalesCode() + " is already paid");
        // The staff member sent it for handover: theirs to leave as it is. The
        // cashier can still correct the note while receiving.
        if (bill.getHandoverSentAt() != null && com.midland.bar.Config.Security.StaffSession.active())
            throw new com.midland.bar.Utils.Exceptions.BusinessException(StaffOrderService.HANDOVER_SENT);

        String method = dto == null || dto.getMethod() == null ? "" : dto.getMethod().trim().toLowerCase();
        // Cash is the default: choosing it (or nothing) clears the note.
        if (method.isEmpty() || "cash".equals(method)) {
            bill.setPaymentNoteMethod(null);
            bill.setPaymentNotePayer(null);
            bill.setPaymentNoteRef(null);
            bill.setPaymentNoteCustomerUid(null);
            bill.setPaymentNoteBy(null);
            bill.setPaymentNoteAt(null);
            return new Response<>(salesOpenedRepository.save(bill));
        }
        boolean customerNote = DebtService.OFFER_METHOD.equals(method) || DebtService.METHOD.equals(method);
        if (customerNote) {
            // Ofa / deni: a Madeni customer, proved by their phone + their own PIN.
            // Or the customer who already typed their PIN on this bill (loyalty).
            boolean onBill = (dto.getPhone() == null || dto.getPhone().isBlank()) && bill.getLoyaltyCustomerUid() != null;
            DebtCustomer customer = debtService.checkForNote(method, onBill ? null : dto.getPhone(), dto.getPin(),
                    onBill ? bill.getLoyaltyCustomerUid() : null, barSalesRepository.billTotal(bill.getUid()));
            bill.setPaymentNoteMethod(method);
            bill.setPaymentNotePayer(customer.getName());
            bill.setPaymentNoteRef(null);
            bill.setPaymentNoteCustomerUid(customer.getUid());
            // Their bill counts towards their loyalty reward too.
            bill.setLoyaltyCustomerUid(customer.getUid());
            bill.setLoyaltyCustomerName(customer.getName());
            bill.setPaymentNoteBy(LoggerUser.getEmail());
            bill.setPaymentNoteAt(com.midland.bar.Utils.Offline.OfflineContext.now());
            return new Response<>(salesOpenedRepository.save(bill));
        }
        if (!METHODS.contains(method))
            return new Response<>("Choose how they paid (cash, M-Pesa, Tigo Pesa, Airtel Money, HaloPesa, bank, offer or credit)");
        String payer = dto.getPayerName() == null ? "" : dto.getPayerName().trim().replaceAll("\\s+", " ");
        if (payer.isEmpty())
            return new Response<>("Enter the name the payment came from");
        if (payer.length() > 80)
            return new Response<>("The name is too long");
        String ref = dto.getReference() == null ? "" : dto.getReference().trim();
        if (ref.length() > 40)
            return new Response<>("The reference is too long");

        bill.setPaymentNoteMethod(method);
        bill.setPaymentNotePayer(payer.toUpperCase());
        bill.setPaymentNoteRef(ref.isEmpty() ? null : ref.toUpperCase());
        bill.setPaymentNoteCustomerUid(null);
        bill.setPaymentNoteBy(LoggerUser.getEmail());
        bill.setPaymentNoteAt(com.midland.bar.Utils.Offline.OfflineContext.now());
        return new Response<>(salesOpenedRepository.save(bill));
    }

    /**
     * Every bill noted "paid by phone" between two days (inclusive), for the
     * manager to check the names against the M-Pesa / Tigo Pesa messages:
     * who paid, how, the reference, the bill and its amount, whose bill it
     * is, and whether the cashier has taken the payment yet.
     */
    public com.midland.bar.Utils.Responses.ResponseList<Map<String, Object>> paymentNotes(java.time.LocalDate from, java.time.LocalDate to) {
        String branchUID = LoggerUser.getBranchUIDOrMain();
        java.time.LocalDate start = from == null ? java.time.LocalDate.now() : from;
        java.time.LocalDate end = to == null || to.isBefore(start) ? start : to;
        List<Map<String, Object>> rows = new ArrayList<>();
        List<SalesOpened> bills = salesOpenedRepository.findPaymentNotes(branchUID, start.atStartOfDay(), end.plusDays(1).atStartOfDay());
        // Unpaid bills have no amount yet: their lines' totals, in one query for all of them.
        List<String> unpaid = bills.stream().filter(b -> !"PAID".equals(b.getPaymentStatus()) || b.getBill() == null).map(SalesOpened::getUid).toList();
        Map<String, Long> totals = new java.util.HashMap<>();
        if (!unpaid.isEmpty())
            for (Object[] t : barSalesRepository.billTotals(unpaid))
                totals.put((String) t[0], ((Number) t[1]).longValue());
        for (SalesOpened bill : bills) {
            Map<String, Object> row = new java.util.LinkedHashMap<>();
            row.put("billUid", bill.getUid());
            row.put("salesCode", bill.getSalesCode());
            row.put("method", bill.getPaymentNoteMethod());
            row.put("payerName", bill.getPaymentNotePayer());
            row.put("reference", bill.getPaymentNoteRef());
            row.put("notedAt", bill.getPaymentNoteAt());
            row.put("notedBy", bill.getPaymentNoteBy());
            row.put("amount", "PAID".equals(bill.getPaymentStatus()) && bill.getBill() != null ? bill.getBill() : totals.getOrDefault(bill.getUid(), 0L));
            row.put("owner", bill.getStaffName() != null ? bill.getStaffName() // never the staff code - it is secret
                    : bill.getOpenedByName() != null ? bill.getOpenedByName() : bill.getOpenedBy());
            row.put("paymentStatus", bill.getPaymentStatus());
            row.put("paidMethod", bill.getPaymentMethod());
            row.put("paidAt", bill.getPaidAt());
            rows.add(row);
        }
        return new com.midland.bar.Utils.Responses.ResponseList<>(rows);
    }

    public Response<Map<String, Object>> receipt(String billUid) {
        String branchUID = Optional.ofNullable(LoggerUser.getBranchUID()).orElse("MAIN_OFFICE");
        SalesOpened bill = salesOpenedRepository.findById(billUid)
                .filter(b -> branchUID.equals(b.getBranchUid()))
                .orElse(null);
        if (bill == null)
            return new Response<>("Open Sale Not Found");
        // A staff member signed in with their code prints their own bills only.
        com.midland.bar.Config.Security.StaffSession.requireOwnBill(bill);

        List<Map<String, Object>> lines = new ArrayList<>();
        for (BarProjection line : barSalesRepository.findBarSalesList(LoggerUser.getBranchUID(), bill.getUid())) {
            Map<String, Object> l = new LinkedHashMap<>();
            l.put("name", line.getServiceName());
            l.put("quantity", line.getQuantity());
            l.put("unitPrice", line.getPrice());
            l.put("lineTotal", line.getLineTotal());
            // The offer that priced it, what it would have cost, free units, discount taken off.
            l.put("listPrice", line.getListPrice());
            l.put("offer", line.getPriceRuleName());
            l.put("freeUnits", line.getFreeUnits());
            l.put("discount", line.getDiscountAmount());
            l.put("offerAmount", line.getOfferAmount());
            lines.add(l);
        }
        List<Map<String, Object>> payments = new ArrayList<>();
        for (BillPayment p : billPaymentRepository.findByBill(bill.getUid(), branchUID)) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("method", p.getMethod());
            m.put("amount", p.getAmount());
            m.put("tendered", p.getTendered());
            m.put("change", p.getChangeGiven());
            if (p.getCustomerName() != null)
                m.put("customerName", p.getCustomerName());
            payments.add(m);
        }

        String branchName = null;
        com.midland.bar.Setting.Model.Branch branch = null;
        try {
            User user = LoggerUser.getUser();
            branch = user.getBranch();
            branchName = branch == null ? null : branch.getBranchName();
        } catch (Exception ignored) {
            // A receipt without the branch name is still a receipt.
        }

        Map<String, Object> receipt = new LinkedHashMap<>();
        receipt.put("uid", bill.getUid());
        receipt.put("code", bill.getSalesCode());
        receipt.put("areaName", bill.getAreaName());
        receipt.put("branchName", branchName);
        // Under the branch name on every slip: where it is and how to call it (owner, 2026-12-04).
        receipt.put("branchAddress", branch == null ? null : branch.getAddress());
        receipt.put("branchRegion", branch == null ? null : branch.getRegion());
        receipt.put("branchPhone", branch == null ? null : branch.getPhone());
        receipt.put("branchEmail", branch == null ? null : branch.getEmail());
        receipt.put("status", bill.getPaymentStatus());
        long total = barSalesRepository.billTotal(bill.getUid());
        receipt.put("total", total);
        // Stored as the cashier's sign-in name; the slip prints their name.
        receipt.put("paidBy", displayName(bill.getPaidBy()));
        // A Staff Sell bill was served by its staff member, not by whoever took the money.
        receipt.put("staffName", bill.getStaffName());
        receipt.put("paidAt", bill.getPaidAt());
        // TRA details the CEO set (Mipangilio > Tawi), printed under the branch name.
        systemSettingRepository.findByBranchUid(branchUID).ifPresent(st -> {
            receipt.put("taxTin", st.getTaxTin());
            receipt.put("taxVrn", st.getTaxVrn());
            receipt.put("efdSerial", st.getEfdSerial());
        });
        // The branch's own TIN, when set, in place of the system-wide one.
        if (branch != null && branch.getTin() != null && !branch.getTin().isBlank())
            receipt.put("taxTin", branch.getTin());
        receipt.put("discountTotal", lines.stream().mapToInt(x -> x.get("discount") == null ? 0 : ((Number) x.get("discount")).intValue()).sum());
        // Given free as a customer's offer: one line under the items, with whose.
        List<com.midland.bar.Bar.Model.OfferUse> offers = offerUseRepository.ofBill(bill.getUid());
        long offerTotal = offers.stream().mapToInt(com.midland.bar.Bar.Model.OfferUse::getAmount).sum();
        String offerCustomer = offers.isEmpty() ? null : offers.get(0).getCustomerName();
        // Not paid yet: the loyalty offer that will come off it, so the printed bill shows what is left to pay.
        if (offers.isEmpty() && "PENDING".equals(bill.getPaymentStatus()) && bill.getLoyaltyCustomerUid() != null) {
            offerTotal = loyaltyService.autoOffer(bill, total);
            offerCustomer = offerTotal > 0 ? bill.getLoyaltyCustomerName() : null;
        }
        receipt.put("offerTotal", offerTotal);
        receipt.put("offerCustomer", offerCustomer);
        receipt.put("toPay", Math.max(0, total - offerTotal));
        // Asante (owner, 2026-12-15): thank-yous for the waiter on this bill - apart from the bill's total.
        long asante = tableCallRepository.findAsanteOfBill(bill.getUid()).stream()
                .mapToLong(c -> c.getPayAmount() == null ? 0 : c.getPayAmount()).sum();
        receipt.put("asanteTotal", asante);
        receipt.put("traReceiptNo", bill.getTraReceiptNo());
        receipt.put("traVerifyCode", bill.getTraVerifyCode());
        receipt.put("lines", lines);
        receipt.put("payments", payments);
        // An unpaid waiter's bill prints its own QR: the customer scans it to see the bill and order onto it.
        if ("PENDING".equals(bill.getPaymentStatus()) && bill.getStaffUid() != null)
            receipt.put("customerToken", billQrService.tokenOf(bill));
        return new Response<>(receipt);
    }

    /** A login's full name, or the login itself if there is no name to show. */
    private String displayName(String login) {
        if (login == null || login.isBlank()) {
            return login;
        }
        String name = userRepository.findFullNameByLogin(login);
        return name == null || name.isBlank() ? login : name;
    }
}
