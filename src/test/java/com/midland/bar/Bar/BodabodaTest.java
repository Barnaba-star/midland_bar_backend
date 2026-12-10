package com.midland.bar.Bar;

import com.midland.bar.Bar.Dto.*;
import com.midland.bar.Bar.Model.*;
import com.midland.bar.Bar.Referrer.ReferrerService;
import com.midland.bar.Bar.Repository.BarSalesRepository;
import com.midland.bar.Bar.Repository.StaffCommissionsRepository;
import com.midland.bar.Bar.Service.BarService;
import com.midland.bar.Bar.Service.StaffSellService;
import com.midland.bar.Config.Security.LoggerUser;
import com.midland.bar.Uaa.Model.User;
import com.midland.bar.Uaa.Repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** A bodaboda's code on a bill takes half the waiter's commission (owner, 2026-12-07). */
@SpringBootTest
@org.junit.jupiter.api.Tag("local")
@Transactional
class BodabodaTest {

    private static final String MSHIKAKI = "7b57124d-a41d-40e2-b5e5-54fce93123f8";

    @Autowired UserRepository userRepository;
    @Autowired BarService barService;
    @Autowired StaffSellService staffSellService;
    @Autowired ReferrerService referrerService;
    @Autowired BarSalesRepository barSalesRepository;
    @Autowired StaffCommissionsRepository staffCommissionsRepository;
    @Autowired com.midland.bar.Bar.Service.WorkShiftService workShiftService;
    @Autowired com.midland.bar.Bar.Repository.BarStaffRepository barStaffRepository;

    private BarStaff waiter;
    private BarStaff other;

    @BeforeEach
    void setUp() {
        User user = userRepository.findByUsernameForAuthentication("root@root.com");
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(user, null, List.of()));
        workShiftService.open();
        waiter = staff("Juma", "Mussa", "0700000021");
        other = staff("Asha", "Kombo", "0700000022");
    }

    private BarStaff staff(String first, String last, String phone) {
        BarStaffDTO s = new BarStaffDTO();
        s.setFirstName(first);
        s.setLastName(last);
        s.setPhoneNumber(phone);
        s.setBarCategory(StaffCategory.values()[0].name());
        s.setStaffCode("");
        return barService.saveBarStaff(s).getData();
    }

    private int owed(String staffUid) {
        return staffCommissionsRepository.findCommission(staffUid, LoggerUser.getBranchUIDOrMain(), LocalDate.now())
                .map(c -> c.getRemainingAmount() == null ? 0 : c.getRemainingAmount()).orElse(0);
    }

    private void sell(SalesOpened bill, int qty) {
        SaleItemsDTO sale = new SaleItemsDTO();
        sale.setSalesOpenedUID(bill.getUid());
        SaleItemsDTO.Item item = new SaleItemsDTO.Item();
        item.setBarServiceUID(MSHIKAKI);
        item.setQuantity(qty);
        sale.setItems(List.of(item));
        assertNotNull(barService.addItemsToBill(sale).getData());
    }

    @Test
    void hisCodeTakesHalfTheWaitersCommissionAndStaysHisForGood() {
        assertNull(referrerService.register(Map.of("name", "Hamisi  Juma", "phone", "+255 712 000 333")).getData(), "a new agent needs his ID number");
        Map<String, Object> rider = referrerService.register(Map.of("name", "Hamisi  Juma", "phone", "+255 712 000 333", "idNumber", "19900101-12345-00001-23")).getData();
        assertNotNull(rider);
        String code = (String) rider.get("code");
        assertTrue(code.matches("B\\d{4}"), "a B-code: " + code);
        assertEquals(code, referrerService.register(Map.of("name", "Hamisi Juma", "phone", "0712000333")).getData().get("code"),
                "the same phone gets the same code back");
        String riderUid = (String) rider.get("uid");
        assertTrue(barStaffRepository.findBarStaffList(LoggerUser.getBranchUIDOrMain()).stream().noneMatch(s -> s.getUid().equals(riderUid)),
                "not in the staff lists");
        assertNull(staffSellService.findByCode(code).getData(), "his code does not open Staff Sell");

        // Waiter with no rider: earns it all.
        StaffBillDTO plain = new StaffBillDTO();
        plain.setStaffCode(other.getStaffCode());
        sell(openOnDuty(plain).getData(), 2);
        int whole = owed(other.getUid());
        assertTrue(whole > 0);

        // Opened with the rider's code: half each.
        StaffBillDTO b = new StaffBillDTO();
        b.setStaffCode(waiter.getStaffCode());
        b.setReferrerCode(code.substring(1)); // typed without the B
        SalesOpened bill = openOnDuty(b).getData();
        assertEquals(riderUid, bill.getReferrerUid());
        sell(bill, 2);
        assertEquals(whole / 2, owed(riderUid), "his half");
        assertEquals(whole - whole / 2, owed(waiter.getUid()), "the waiter's half");
        assertNull(referrerService.attach(bill.getUid(), code).getData(), "once per bill");

        // Handed to a colleague: only the waiter's half moves.
        BillTransferDTO t = new BillTransferDTO();
        t.setBillUid(bill.getUid());
        t.setToStaffUid(other.getUid());
        t.setReason("anatoka zamu");
        assertNotNull(barService.transferBill(t).getData());
        assertEquals(whole / 2, owed(riderUid), "his half stays his");
        assertEquals(0, owed(waiter.getUid()));

        // A code put on later: the lines already there are split too.
        StaffBillDTO late = new StaffBillDTO();
        late.setStaffCode(waiter.getStaffCode());
        SalesOpened second = openOnDuty(late).getData();
        sell(second, 2);
        assertEquals(whole, owed(waiter.getUid()));
        assertNotNull(referrerService.attach(second.getUid(), code).getData());
        assertEquals(whole - whole / 2, owed(waiter.getUid()));
        assertEquals(2 * (whole / 2), owed(riderUid));
        assertNull(openOnDuty(withCode("B0000")).getData(), "a wrong code: no bill");

        // Namaliza zamu: no bills shown, none opened, until Naanza zamu (owner, 2026-12-07).
        staffSellService.setDuty(waiter.getStaffCode(), false);
        var off = staffSellService.findByCode(waiter.getStaffCode()).getData();
        assertEquals(true, off.get("offDuty"));
        assertTrue(((java.util.List<?>) off.get("bills")).isEmpty(), "bills hidden off zamu");
        StaffBillDTO offBill = new StaffBillDTO();
        offBill.setStaffCode(waiter.getStaffCode());
        assertNull(staffSellService.openBill(offBill).getData(), "no bill off zamu");
        staffSellService.setDuty(waiter.getStaffCode(), true);
        assertFalse(((java.util.List<?>) staffSellService.findByCode(waiter.getStaffCode()).getData().get("bills")).isEmpty(), "back on zamu: there again");
    }

    private StaffBillDTO withCode(String c) {
        StaffBillDTO b = new StaffBillDTO();
        b.setStaffCode(waiter.getStaffCode());
        b.setReferrerCode(c);
        return b;
    }

    /** Bills open only on zamu (owner, 2026-12-07). */
    private com.midland.bar.Utils.Responses.Response<com.midland.bar.Bar.Model.SalesOpened> openOnDuty(com.midland.bar.Bar.Dto.StaffBillDTO b) {
        if (b != null && b.getStaffCode() != null)
            staffSellService.setDuty(b.getStaffCode(), true);
        return staffSellService.openBill(b);
    }
}
