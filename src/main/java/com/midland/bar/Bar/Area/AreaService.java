package com.midland.bar.Bar.Area;

import com.midland.bar.Bar.Model.BarServiceEntity;
import com.midland.bar.Bar.Model.SalesOpened;
import com.midland.bar.Bar.Repository.BarServiceRepository;
import com.midland.bar.Bar.Repository.SalesOpenedRepository;
import com.midland.bar.Bar.Service.ReportRange;
import com.midland.bar.Bar.Table.BarTable;
import com.midland.bar.Bar.Table.BarTableRepository;
import com.midland.bar.Config.Security.LoggerUser;
import com.midland.bar.Config.Security.StaffSession;
import com.midland.bar.Utils.Exceptions.BusinessException;
import com.midland.bar.Utils.Responses.Response;
import com.midland.bar.Utils.Responses.ResponseList;
import com.midland.bar.Utils.TxMemo;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.*;

/**
 * Areas of a branch with their own prices (owner, 2026-12-03). The owner
 * names the areas (VIP, Garden...) in Setting; each service can have a price
 * per area (blank = its own, Kawaida, price); a bill is opened in an area -
 * asked when the bill opens, or from the table's QR - and every item added to
 * it is priced for that area. Happy hours and offers then work from that price.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class AreaService {

    public static final String KAWAIDA = "Kawaida";
    private static final int MAX_AREAS = 10;

    private final BarAreaRepository areaRepository;
    private final ServiceAreaPriceRepository priceRepository;
    private final SalesOpenedRepository salesOpenedRepository;
    private final BarTableRepository tableRepository;
    private final BarServiceRepository barServiceRepository;
    private final com.midland.bar.Bar.Repository.BarStaffRepository barStaffRepository;
    private final NamedParameterJdbcTemplate jdbc;

    private static String branch() {
        return LoggerUser.getBranchUIDOrMain();
    }

    // ---- Areas -------------------------------------------------------------

    public ResponseList<BarArea> list() {
        return new ResponseList<>(areaRepository.findAllInBranch(branch()));
    }

    public List<BarArea> listIn(String branchUid) {
        return areaRepository.findAllInBranch(branchUid);
    }

    @Transactional
    public Response<BarArea> save(String uid, String rawName) {
        String b = branch();
        String name = rawName == null ? "" : rawName.trim().replaceAll("\\s+", " ");
        if (name.length() < 2)
            return new Response<>("Andika jina la eneo (mfano VIP, Garden)");
        if (name.length() > 40)
            return new Response<>("Jina la eneo ni refu mno");
        if (name.equalsIgnoreCase(KAWAIDA))
            return new Response<>("Kawaida ipo tayari - ni bei ya kawaida ya kila huduma");
        List<BarArea> all = areaRepository.findAllInBranch(b);
        for (BarArea a : all)
            if (a.getName().equalsIgnoreCase(name) && !a.getUid().equals(uid))
                return new Response<>("Eneo " + name + " lipo tayari");
        BarArea area;
        if (uid == null) {
            if (all.size() >= MAX_AREAS)
                return new Response<>("Maeneo yasizidi " + MAX_AREAS);
            area = new BarArea();
            area.setSortOrder(all.size() + 1);
        } else {
            area = areaRepository.findInBranch(uid, b).orElse(null);
            if (area == null)
                return new Response<>("Eneo halipo");
        }
        area.setName(name);
        BarArea saved = areaRepository.save(area);
        log.info("{} saved area {} ({})", LoggerUser.getEmail(), name, saved.getUid());
        return new Response<>(saved);
    }

    /** Taken away: its prices stop, its tables go back to Kawaida. Bills keep the name they had. */
    @Transactional
    public Response<Boolean> remove(String uid) {
        String b = branch();
        BarArea area = areaRepository.findInBranch(uid, b).orElse(null);
        if (area == null)
            return new Response<>("Eneo halipo");
        area.setIsActive(false);
        areaRepository.save(area);
        for (BarTable t : tableRepository.findAllInBranch(b))
            if (uid.equals(t.getAreaUid())) {
                t.setAreaUid(null);
                tableRepository.save(t);
            }
        jdbc.update("UPDATE service_area_prices SET is_active = false WHERE area_uid = :a", new MapSqlParameterSource("a", uid));
        jdbc.update("UPDATE bar_staffs SET area_uid = NULL WHERE area_uid = :a", new MapSqlParameterSource("a", uid));
        log.info("{} removed area {}", LoggerUser.getEmail(), area.getName());
        return new Response<>(true);
    }

    // ---- Prices ------------------------------------------------------------

    /** Every area price in the branch: serviceUid -> {areaUid: price}. */
    public Response<Map<String, Map<String, Integer>>> prices() {
        Map<String, Map<String, Integer>> out = new LinkedHashMap<>();
        Set<String> live = new HashSet<>();
        areaRepository.findAllInBranch(branch()).forEach(a -> live.add(a.getUid()));
        for (ServiceAreaPrice p : priceRepository.findAllInBranch(branch()))
            if (live.contains(p.getAreaUid()))
                out.computeIfAbsent(p.getServiceUid(), k -> new LinkedHashMap<>()).put(p.getAreaUid(), p.getPrice());
        return new Response<>(out);
    }

    /** One service's prices per area. A blank or 0 price takes the area's price off (back to Kawaida). */
    @Transactional
    public Response<Map<String, Integer>> setPrices(String serviceUid, Map<String, Integer> byArea) {
        String b = branch();
        BarServiceEntity service = barServiceRepository.findById(serviceUid)
                .filter(s -> b.equals(s.getBranchUid())).orElse(null);
        if (service == null)
            return new Response<>("Huduma haipo");
        Set<String> live = new HashSet<>();
        areaRepository.findAllInBranch(b).forEach(a -> live.add(a.getUid()));
        Map<String, Integer> out = new LinkedHashMap<>();
        for (Map.Entry<String, Integer> e : (byArea == null ? Map.<String, Integer>of() : byArea).entrySet()) {
            String areaUid = e.getKey();
            if (!live.contains(areaUid))
                return new Response<>("Eneo halipo");
            Integer price = e.getValue();
            ServiceAreaPrice row = priceRepository.find(serviceUid, areaUid).orElse(null);
            if (price == null || price <= 0) {
                if (row != null) {
                    row.setIsActive(false);
                    priceRepository.save(row);
                }
                continue;
            }
            if (row == null) {
                row = new ServiceAreaPrice();
                row.setServiceUid(serviceUid);
                row.setAreaUid(areaUid);
            }
            row.setPrice(price);
            priceRepository.save(row);
            out.put(areaUid, price);
        }
        TxMemo.forget("areaPrices:");
        log.info("{} set area prices of {}: {}", LoggerUser.getEmail(), service.getServiceName(), out);
        return new Response<>(out);
    }

    /** The menu price of [service] in [areaUid]: the area's own price, else the service's. */
    public int listPrice(BarServiceEntity service, String areaUid) {
        int own = service.getPrice() == null ? 0 : service.getPrice();
        if (areaUid == null)
            return own;
        Map<String, Integer> byPair = TxMemo.get("areaPrices:" + service.getBranchUid(), () -> {
            Set<String> live = new HashSet<>();
            areaRepository.findAllInBranch(service.getBranchUid()).forEach(a -> live.add(a.getUid()));
            Map<String, Integer> m = new HashMap<>();
            for (ServiceAreaPrice p : priceRepository.findAllInBranch(service.getBranchUid()))
                if (live.contains(p.getAreaUid()))
                    m.put(p.getServiceUid() + "|" + p.getAreaUid(), p.getPrice());
            return m;
        });
        Integer p = byPair.get(service.getUid() + "|" + areaUid);
        return p == null || p <= 0 ? own : p;
    }

    /** The area a bill is in (null = Kawaida). */
    public String areaOfBill(String billUid) {
        if (billUid == null)
            return null;
        return TxMemo.get("billArea:" + billUid, () -> salesOpenedRepository.findById(billUid)
                .map(SalesOpened::getAreaUid).orElse(null));
    }

    // ---- Bills and tables ---------------------------------------------------

    /** Puts a new bill in an area; throws when the area is not the branch's. Null or blank = Kawaida. */
    public void placeBill(SalesOpened bill, String areaUid) {
        if (areaUid == null || areaUid.isBlank()) {
            bill.setAreaUid(null);
            bill.setAreaName(null);
            return;
        }
        BarArea area = areaRepository.findInBranch(areaUid, branch())
                .orElseThrow(() -> new BusinessException("Eneo halipo"));
        bill.setAreaUid(area.getUid());
        bill.setAreaName(area.getName());
    }

    /** A bill opened from a table takes the table's area. */
    public void placeBillAtTable(SalesOpened bill, String tableUid) {
        if (tableUid == null)
            return;
        tableRepository.findById(tableUid).map(BarTable::getAreaUid).ifPresent(a ->
                areaRepository.findInBranch(a, bill.getBranchUid() != null ? bill.getBranchUid() : branch()).ifPresent(area -> {
                    bill.setAreaUid(area.getUid());
                    bill.setAreaName(area.getName());
                }));
    }

    /**
     * The customer moved (Kawaida -> VIP): items added from now on take the new
     * area's prices; what is already on the bill keeps its price.
     */
    @Transactional
    public Response<SalesOpened> moveBill(String billUid, String areaUid) {
        SalesOpened bill = salesOpenedRepository.findById(billUid)
                .filter(s -> branch().equals(s.getBranchUid())).orElse(null);
        if (bill == null)
            return new Response<>("Bili haipo");
        if (!"PENDING".equals(bill.getPaymentStatus()))
            return new Response<>("Bili " + bill.getSalesCode() + " imeshalipwa");
        if (StaffSession.active() && !Objects.equals(StaffSession.staffUid(), bill.getStaffUid()))
            return new Response<>("Si bili yako");
        placeBill(bill, areaUid);
        TxMemo.forget("billArea:");
        SalesOpened saved = salesOpenedRepository.save(bill);
        log.info("{} moved bill {} to area {}", LoggerUser.getEmail(), bill.getSalesCode(),
                bill.getAreaName() == null ? KAWAIDA : bill.getAreaName());
        return new Response<>(saved);
    }

    @Transactional
    public Response<BarTable> setTableArea(String tableUid, String areaUid) {
        String b = branch();
        BarTable t = tableRepository.findInBranch(tableUid, b).orElse(null);
        if (t == null)
            return new Response<>("Meza haipo");
        if (areaUid != null && !areaUid.isBlank()) {
            if (areaRepository.findInBranch(areaUid, b).isEmpty())
                return new Response<>("Eneo halipo");
            t.setAreaUid(areaUid);
        } else {
            t.setAreaUid(null);
        }
        return new Response<>(tableRepository.save(t));
    }

    /** The area a waiter serves; their bills open there. Blank = asked each time. */
    @Transactional
    public Response<com.midland.bar.Bar.Model.BarStaff> setStaffArea(String staffUid, String areaUid) {
        String b = branch();
        var staff = barStaffRepository.findBarStaffByUID(staffUid, b).orElse(null);
        if (staff == null)
            return new Response<>("Mhudumu hayupo");
        if (areaUid != null && !areaUid.isBlank()) {
            BarArea area = areaRepository.findInBranch(areaUid, b).orElse(null);
            if (area == null)
                return new Response<>("Eneo halipo");
            staff.setAreaUid(area.getUid());
        } else {
            staff.setAreaUid(null);
        }
        log.info("{} put staff {} in area {}", LoggerUser.getEmail(), staffUid, staff.getAreaUid());
        return new Response<>(barStaffRepository.save(staff));
    }

    // ---- Report ------------------------------------------------------------

    /** Sales per area in the period: [{area, amount, bills}], Kawaida first. */
    public ResponseList<Map<String, Object>> report(String filter) {
        LocalDateTime[] range = ReportRange.of(filter == null ? "TODAY" : filter.toUpperCase());
        var p = new MapSqlParameterSource("b", branch()).addValue("from", range[0]).addValue("to", range[1]);
        List<Map<String, Object>> rows = new ArrayList<>();
        jdbc.query("""
                SELECT COALESCE(o.area_name, '') AS area, COALESCE(SUM(s.line_total), 0) AS amount,
                       COUNT(DISTINCT s.sales_opened) AS bills
                FROM bar_sales s JOIN sales_opened o ON o.uid = s.sales_opened
                WHERE s.branch_uid = :b AND s.is_active = true AND s.sold_at >= :from AND s.sold_at < :to
                GROUP BY COALESCE(o.area_name, '')
                ORDER BY COALESCE(o.area_name, '') = '' DESC, amount DESC
                """, p, rs -> {
            Map<String, Object> r = new LinkedHashMap<>();
            String a = rs.getString("area");
            r.put("area", a == null || a.isEmpty() ? KAWAIDA : a);
            r.put("amount", rs.getLong("amount"));
            r.put("bills", rs.getLong("bills"));
            rows.add(r);
        });
        return new ResponseList<>(rows);
    }
}
