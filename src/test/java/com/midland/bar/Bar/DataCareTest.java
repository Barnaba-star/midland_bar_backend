package com.midland.bar.Bar;

import com.midland.bar.Bar.Dto.*;
import com.midland.bar.Bar.Model.*;
import com.midland.bar.Bar.Repository.SalesOpenedRepository;
import com.midland.bar.Bar.Service.BarService;
import com.midland.bar.Bar.Service.StaffSellService;
import com.midland.bar.Config.Security.LoggerUser;
import com.midland.bar.DataCare.*;
import com.midland.bar.Uaa.Model.User;
import com.midland.bar.Uaa.Repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Old records go to the archive with their totals kept, and come back whole (owner, 2026-12-07). */
@SpringBootTest
@org.junit.jupiter.api.Tag("local")
@Transactional
class DataCareTest {

    private static final String MSHIKAKI = "7b57124d-a41d-40e2-b5e5-54fce93123f8";

    @Autowired UserRepository userRepository;
    @Autowired BarService barService;
    @Autowired StaffSellService staffSellService;
    @Autowired SalesOpenedRepository salesOpenedRepository;
    @Autowired com.midland.bar.Bar.Service.WorkShiftService workShiftService;
    @Autowired ArchiveService archiveService;
    @Autowired DataCareService dataCareService;
    @Autowired HousekeepingService housekeepingService;
    @Autowired FileStore fileStore;
    @Autowired JdbcTemplate jdbc;
    @Autowired jakarta.persistence.EntityManager em;

    @Test
    void anOldPaidBillGoesWithItsLinesKeepsItsTotalsAndComesBack() throws Exception {
        User user = userRepository.findByUsernameForAuthentication("root@root.com");
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(user, null, List.of()));
        workShiftService.open();
        String branch = LoggerUser.getBranchUIDOrMain();
        BarStaffDTO s = new BarStaffDTO();
        s.setFirstName("Asha");
        s.setLastName("Archive");
        s.setPhoneNumber("0700000091");
        s.setBarCategory(StaffCategory.values()[0].name());
        s.setStaffCode("");
        BarStaff staff = barService.saveBarStaff(s).getData();
        staffSellService.setDuty(staff.getStaffCode(), true);
        StaffBillDTO b = new StaffBillDTO();
        b.setStaffCode(staff.getStaffCode());
        SalesOpened bill = staffSellService.openBill(b).getData();
        SaleItemsDTO sale = new SaleItemsDTO();
        sale.setSalesOpenedUID(bill.getUid());
        SaleItemsDTO.Item item = new SaleItemsDTO.Item();
        item.setBarServiceUID(MSHIKAKI);
        item.setQuantity(3);
        sale.setItems(List.of(item));
        assertNotNull(barService.addItemsToBill(sale).getData());

        em.flush();
        // Paid, long ago: everything about it dated 2001.
        LocalDate old = LocalDate.of(2001, 3, 10);
        jdbc.update("UPDATE sales_opened SET payment_status = 'PAID', created_at = ? WHERE uid = ?", old, bill.getUid());
        jdbc.update("UPDATE bar_sales SET created_at = ? WHERE sales_opened = ?", old, bill.getUid());
        jdbc.update("UPDATE bar_reports SET created_at = ? WHERE bar_sales IN (SELECT uid FROM bar_sales WHERE sales_opened = ?)", old, bill.getUid());
        // A pending bill of that day stays.
        SalesOpened pending = staffSellService.openBill(b).getData();
        em.flush();
        jdbc.update("UPDATE sales_opened SET created_at = ? WHERE uid = ?", old, pending.getUid());

        LocalDate cut = LocalDate.of(2001, 4, 1);
        Map<String, Long> would = archiveService.count(branch, cut);
        assertEquals(1L, would.get("sales_opened"), "the paid bill, not the pending one: " + would);
        assertTrue(would.get("bar_sales") >= 1 && would.get("bar_reports") >= 1, "its lines follow: " + would);

        ArchiveBatch batch = archiveService.archive(branch, cut, "MANUAL", "test");
        try {
            assertNotNull(batch);
            assertEquals(1L, batch.getBills());
            assertTrue(fileStore.exists(batch.getFile()), "the file is written first");
            assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM sales_opened WHERE uid = ?", Integer.class, bill.getUid()));
            assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM sales_opened WHERE uid = ?", Integer.class, pending.getUid()), "unpaid stays");
            assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM bar_sales WHERE sales_opened = ?", Integer.class, bill.getUid()));

            Map<String, Object> totals = archiveService.oldTotals(branch, LocalDate.of(2001, 1, 1), LocalDate.of(2001, 12, 31));
            List<?> months = (List<?>) totals.get("months");
            assertEquals(1, months.size());
            assertEquals(1L, ((Number) ((Map<?, ?>) months.get(0)).get("bills")).longValue());
            assertFalse(((List<?>) totals.get("items")).isEmpty(), "the item totals stay");
            assertFalse(((List<?>) totals.get("staff")).isEmpty(), "the staff totals stay");

            long back = archiveService.restore(batch.getUid(), "test");
            assertEquals(batch.getRows(), back, "every row back");
            assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM sales_opened WHERE uid = ?", Integer.class, bill.getUid()));
            assertEquals(would.get("bar_sales").intValue(), jdbc.queryForObject("SELECT COUNT(*) FROM bar_sales WHERE sales_opened = ?", Integer.class, bill.getUid()));
            assertTrue(((List<?>) archiveService.oldTotals(branch, LocalDate.of(2001, 1, 1), LocalDate.of(2001, 12, 31)).get("months")).isEmpty(), "totals go with the restore");
            assertThrows(IllegalStateException.class, () -> archiveService.restore(batch.getUid(), "test"), "only once");
        } finally {
            if (batch != null)
                java.nio.file.Files.deleteIfExists(java.nio.file.Paths.get(System.getProperty("user.dir"), "uploads").resolve(batch.getFile()));
        }

        Map<String, Object> usage = dataCareService.usage();
        assertTrue(((Number) usage.get("dbBytes")).longValue() > 0);
        assertNotNull(usage.get("branches"));
        assertNotNull(housekeepingService.run().get("rows"));
    }
}
