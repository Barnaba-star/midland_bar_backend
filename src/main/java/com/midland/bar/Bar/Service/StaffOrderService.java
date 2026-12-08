package com.midland.bar.Bar.Service;

import com.midland.bar.Bar.Dto.SaleItemsDTO;
import com.midland.bar.Bar.Dto.StaffOrderItemDTO;
import com.midland.bar.Bar.Dto.StaffOrderRejectDTO;
import com.midland.bar.Bar.Model.BarServiceEntity;
import com.midland.bar.Bar.Model.BarStaff;
import com.midland.bar.Bar.Model.SalesOpened;
import com.midland.bar.Bar.Model.ServiceKind;
import com.midland.bar.Bar.Model.StaffOrder;
import com.midland.bar.Bar.Model.StaffOrderLine;
import com.midland.bar.Bar.Repository.BarServiceRepository;
import com.midland.bar.Bar.Repository.SalesOpenedRepository;
import com.midland.bar.Bar.Repository.StaffOrderRepository;
import com.midland.bar.Config.Security.LoggerUser;
import com.midland.bar.Utils.Exceptions.BusinessException;
import com.midland.bar.Utils.Responses.Response;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.Optional;

/**
 * Staff orders and the supervisor. At Staff Sell, "Add Service" writes onto
 * the bill's waiting (DRAFT) order instead of the bill. Handing over - switch
 * staff, or Send - sends it. The supervisor receives it, which is the moment
 * it becomes a sale (stock, bill, split, the staff member's commission), or
 * rejects it with a reason. Until then the drinks do not leave the counter.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class StaffOrderService {

    private final com.midland.bar.Bar.StoreLocation.StoreLocationRepository storeLocationRepository;
    private final com.midland.bar.Bar.StoreLocation.StoreKeeperRepository storeKeeperRepository;

    /** Marks a plain return (Rudisha) in an exchange note. */
    public static final String RETURN_NOTE = "RUDISHA";
    private final com.midland.bar.Utils.MoneyLock moneyLock;
    private final com.midland.bar.Bar.Area.AreaService areaService;

    /** Selling and paying out need the login's shift open. */
    private final WorkShiftService workShiftService;
    private final StaffOrderRepository staffOrderRepository;
    private final SalesOpenedRepository salesOpenedRepository;
    private final BarServiceRepository barServiceRepository;
    private final BarService barService;
    private final com.midland.bar.Bar.Repository.BarSalesRepository barSalesRepository;
    private final com.midland.bar.Utils.Offline.OfflineOps offlineOps;
    private final org.springframework.jdbc.core.JdbcTemplate jdbcTemplate;

    /** Rejected orders stay on the staff member's bill this long, so they see why. */
    private static final int REJECTED_SHOWN_HOURS = 12;

    /** Write an item onto the bill's waiting order (one is started if there is none). */
    @Transactional
    public Response<StaffOrder> addItem(StaffOrderItemDTO dto) {
        workShiftService.requireOpen();
        String branchUID = branch();
        SalesOpened bill = salesOpenedRepository.findById(dto.getSalesOpenedUID())
                .filter(b -> branchUID.equals(b.getBranchUid()))
                .orElse(null);
        if (bill == null)
            return new Response<>("Open Sale Not Found");
        com.midland.bar.Config.Security.StaffSession.requireOwnBill(bill);
        if (!"PENDING".equals(bill.getPaymentStatus()))
            return new Response<>("Bill " + bill.getSalesCode() + " is already paid - open a new bill");
        if (bill.getStaffUid() == null)
            return new Response<>("Bill " + bill.getSalesCode() + " is not a staff bill");
        requireNoHandoverSent(bill.getStaffUid());

        BarServiceEntity service = barServiceRepository.findBarServiceByUID(dto.getBarServiceUID(), LoggerUser.getBranchUIDOrMain()).orElse(null);
        if (service == null)
            return new Response<>("Service Not Found");
        if (ServiceKind.of(service.getKind()) == ServiceKind.STOCK_ITEM)
            return new Response<>(service.getServiceName() + " is kept in the store, not sold - sell a service made from it");
        if (service.getPrice() == null || service.getPrice() <= 0)
            return new Response<>("No selling price set for " + service.getServiceName());

        // Each item to its station (counter, kitchen, Biss, juice, shisha): one draft per station.
        String station = stationFor(service, branchUID);
        // The counter / store the waiter chose (owner, 2026-12-07): one draft per station and store.
        com.midland.bar.Bar.StoreLocation.StoreLocation store = null;
        // Only a store of the item's own kundi takes it (owner, 2026-12-08): a
        // shisha to a shisha place, a drink to a counter; any other is ignored.
        if (dto.getStoreUid() != null && !dto.getStoreUid().isBlank()) {
            store = storeLocationRepository.findInBranch(dto.getStoreUid().trim(), branchUID).orElse(null);
            if (store == null)
                return new Response<>("Store hiyo haipo tena - chagua nyingine");
            if (!station.equals(com.midland.bar.Bar.StoreLocation.StoreLocationService.kundi(store)))
                store = null;
        }
        final com.midland.bar.Bar.StoreLocation.StoreLocation chosen = store;
        StaffOrder order = staffOrderRepository.findDraftAt(bill.getUid(), branchUID, station, chosen == null ? "" : chosen.getUid()).orElseGet(() -> {
            StaffOrder o = new StaffOrder();
            o.setStation(station);
            if (chosen != null) {
                o.setStoreLocationUid(chosen.getUid());
                o.setStoreName(chosen.getName());
            }
            o.setSalesOpenedUid(bill.getUid());
            o.setSalesCode(bill.getSalesCode());
            o.setStaffUid(bill.getStaffUid());
            o.setStaffCode(bill.getStaffCode());
            o.setStaffName(bill.getStaffName());
            return o;
        });
        String serving = StaffOrderLine.serving(dto.getServing());
        // The same service twice is one line - cold and warm stay apart.
        Optional<StaffOrderLine> same = order.getLines().stream()
                .filter(l -> l.getBarServiceUid().equals(service.getUid()) && java.util.Objects.equals(l.getServing(), serving))
                .findFirst();
        if (same.isPresent()) {
            same.get().setQuantity(same.get().getQuantity() + dto.getQuantity());
            same.get().setUnitPrice(areaService.listPrice(service, bill == null ? null : bill.getAreaUid()));
        } else {
            StaffOrderLine line = new StaffOrderLine();
            line.setOrder(order);
            line.setBarServiceUid(service.getUid());
            line.setServiceName(service.getServiceName());
            line.setQuantity(dto.getQuantity());
            line.setUnitPrice(areaService.listPrice(service, bill == null ? null : bill.getAreaUid()));
            line.setServing(serving);
            order.getLines().add(line);
        }
        log.info("{} wrote {} x{} on {} for the {}", bill.getStaffName(), service.getServiceName(), dto.getQuantity(),
                bill.getSalesCode(), OrderStation.placeName(station));
        return new Response<>(staffOrderRepository.save(order));
    }

    /**
     * A change (Badilisho): the customer wanted something else instead of an
     * item already received - a Serengeti Lite for the Castle Lite. It goes
     * to the station(s) at once, marked as a change, so they know the waiter
     * brings one back and takes the other. Same station: one order carrying
     * both. Different stations (a Castle back to the counter, a Biss from the
     * Biss station): the counter gets the return, the Biss station the new
     * item, both marked. Nothing on the bill changes until it is received.
     */
    @Transactional
    public Response<List<StaffOrder>> exchange(com.midland.bar.Bar.Dto.StaffExchangeDTO dto) {
        workShiftService.requireOpen();
        String branchUID = branch();
        com.midland.bar.Bar.Model.BarSales sold = barSalesRepository.findById(dto.getBarSalesUID())
                .filter(l -> branchUID.equals(l.getBranchUid()))
                .orElse(null);
        if (sold == null || sold.getSalesOpened() == null)
            return new Response<>("Item Not Found");
        SalesOpened bill = salesOpenedRepository.findById(sold.getSalesOpened().getUid()).orElse(null);
        if (bill == null)
            return new Response<>("Open Sale Not Found");
        com.midland.bar.Config.Security.StaffSession.requireOwnBill(bill);
        if (!"PENDING".equals(bill.getPaymentStatus()))
            return new Response<>("Bill " + bill.getSalesCode() + " is already paid - it cannot be changed");
        if (bill.getStaffUid() == null)
            return new Response<>("Bill " + bill.getSalesCode() + " is not a staff bill");
        requireNoHandoverSent(bill.getStaffUid());
        if (staffOrderRepository.countWaitingReturns(sold.getUid()) > 0)
            return new Response<>("A change for this item is already waiting at the station");

        BarServiceEntity oldService = sold.getBarServiceEntity();
        if (oldService == null)
            return new Response<>("Item Not Found");
        int lineQty = sold.getQuantity() == null || sold.getQuantity() < 1 ? 1 : sold.getQuantity();
        int back = dto.getReturnQuantity() == null ? lineQty : dto.getReturnQuantity();
        if (back < 1 || back > lineQty)
            return new Response<>("You can send back between 1 and " + lineQty);

        String oldStation = stationFor(oldService, branchUID);
        LocalDateTime now = LocalDateTime.now();
        StaffOrderLine returned = new StaffOrderLine();
        returned.setBarServiceUid(oldService.getUid());
        returned.setServiceName(oldService.getServiceName());
        returned.setQuantity(back);
        returned.setUnitPrice(sold.getUnitPrice() != null ? sold.getUnitPrice()
                : (sold.getLineTotal() != null ? sold.getLineTotal() / lineQty : oldService.getPrice()));
        returned.setReturnOfSalesUid(sold.getUid());

        // Rudisha: the customer can't finish them (3 beers ordered, 1 drunk) - the rest go back, nothing comes instead.
        // The station receives them back; then they come off the bill (store, commission and all) like a change.
        if (dto.getBarServiceUID() == null || dto.getBarServiceUID().isBlank()) {
            String note = oldService.getServiceName() + " x" + back + " -> " + RETURN_NOTE;
            StaffOrder order = exchangeOrder(bill, oldStation, note, now);
            returned.setOrder(order);
            order.getLines().add(returned);
            log.info("{} return on {}: {}", bill.getStaffName(), bill.getSalesCode(), note);
            return new Response<>(List.of(staffOrderRepository.save(order)));
        }

        if (dto.getQuantity() == null)
            return new Response<>("Enter how many");
        BarServiceEntity service = barServiceRepository.findBarServiceByUID(dto.getBarServiceUID(), LoggerUser.getBranchUIDOrMain()).orElse(null);
        if (service == null)
            return new Response<>("Service Not Found");
        if (ServiceKind.of(service.getKind()) == ServiceKind.STOCK_ITEM)
            return new Response<>(service.getServiceName() + " is kept in the store, not sold - sell a service made from it");
        if (service.getPrice() == null || service.getPrice() <= 0)
            return new Response<>("No selling price set for " + service.getServiceName());

        String note = oldService.getServiceName() + " x" + back + " -> " + service.getServiceName() + " x" + dto.getQuantity();
        String newStation = stationFor(service, branchUID);

        StaffOrderLine wanted = new StaffOrderLine();
        wanted.setBarServiceUid(service.getUid());
        wanted.setServiceName(service.getServiceName());
        wanted.setQuantity(dto.getQuantity());
        wanted.setUnitPrice(areaService.listPrice(service, bill.getAreaUid()));
        wanted.setServing(StaffOrderLine.serving(dto.getServing()));

        List<StaffOrder> sent = new ArrayList<>();
        StaffOrder first = exchangeOrder(bill, oldStation, note, now);
        returned.setOrder(first);
        first.getLines().add(returned);
        if (oldStation.equals(newStation)) {
            wanted.setOrder(first);
            first.getLines().add(wanted);
            sent.add(staffOrderRepository.save(first));
        } else {
            sent.add(staffOrderRepository.save(first));
            StaffOrder second = exchangeOrder(bill, newStation, note, now);
            wanted.setOrder(second);
            second.getLines().add(wanted);
            sent.add(staffOrderRepository.save(second));
        }
        log.info("{} change on {}: {}", bill.getStaffName(), bill.getSalesCode(), note);
        return new Response<>(sent);
    }

    /** One line a customer ordered from a table's window. */
    public record TableItem(String serviceUid, int quantity, String serving) {}

    /**
     * A customer's order from a table (customers' window), taken by someone at
     * the bar for a waiter: it goes on the waiter's bill straight to the
     * station(s), already SENT - one order per station, marked with the table -
     * and becomes a sale (stock, commission) when the station receives it.
     */
    @Transactional
    public List<StaffOrder> sendFromTable(SalesOpened bill, List<TableItem> items, String tableName) {
        String branchUID = branch();
        requireNoHandoverSent(bill.getStaffUid());
        LocalDateTime now = LocalDateTime.now();
        java.util.Map<String, StaffOrder> byStation = new java.util.LinkedHashMap<>();
        for (TableItem it : items) {
            BarServiceEntity service = barServiceRepository.findBarServiceByUID(it.serviceUid(), LoggerUser.getBranchUIDOrMain()).orElse(null);
            if (service == null || ServiceKind.of(service.getKind()) == ServiceKind.STOCK_ITEM || service.getPrice() == null || service.getPrice() <= 0)
                throw new com.midland.bar.Utils.Exceptions.BusinessException("An item on this order is no longer sold");
            String station = stationFor(service, branchUID);
            StaffOrder order = byStation.computeIfAbsent(station, st -> {
                StaffOrder o = new StaffOrder();
                o.setStation(st);
                o.setSalesOpenedUid(bill.getUid());
                o.setSalesCode(bill.getSalesCode());
                o.setStaffUid(bill.getStaffUid());
                o.setStaffCode(bill.getStaffCode());
                o.setStaffName(bill.getStaffName());
                o.setExchange(false);
                o.setExchangeNote(tableName == null ? null : "Oda ya " + tableName);
                o.setStatus(StaffOrder.SENT);
                o.setSentAt(now);
                return o;
            });
            StaffOrderLine line = new StaffOrderLine();
            line.setOrder(order);
            line.setBarServiceUid(service.getUid());
            line.setServiceName(service.getServiceName());
            line.setQuantity(it.quantity());
            line.setUnitPrice(areaService.listPrice(service, bill == null ? null : bill.getAreaUid()));
            line.setServing(StaffOrderLine.serving(it.serving()));
            order.getLines().add(line);
        }
        List<StaffOrder> sent = new ArrayList<>();
        for (StaffOrder o : byStation.values())
            sent.add(staffOrderRepository.save(o));
        log.info("{}: order from {} on {} ({} station orders)", bill.getStaffName(), tableName, bill.getSalesCode(), sent.size());
        return sent;
    }

    private static StaffOrder exchangeOrder(SalesOpened bill, String station, String note, LocalDateTime now) {
        StaffOrder o = new StaffOrder();
        o.setStation(station);
        o.setSalesOpenedUid(bill.getUid());
        o.setSalesCode(bill.getSalesCode());
        o.setStaffUid(bill.getStaffUid());
        o.setStaffCode(bill.getStaffCode());
        o.setStaffName(bill.getStaffName());
        o.setExchange(true);
        o.setExchangeNote(note);
        o.setStatus(StaffOrder.SENT);
        o.setSentAt(now);
        return o;
    }

    /** Take a line off an order the staff member has not sent yet. */
    @Transactional
    public Response<StaffOrder> removeLine(String orderUid, String lineUid) {
        StaffOrder order = staffOrderRepository.findByUid(orderUid, branch()).orElse(null);
        if (order == null)
            return new Response<>("Order Not Found");
        com.midland.bar.Config.Security.StaffSession.requireOwnStaff(order.getStaffUid());
        if (!StaffOrder.DRAFT.equals(order.getStatus()))
            return new Response<>("This order is already with the supervisor");
        requireNoHandoverSent(order.getStaffUid());
        boolean removed = order.getLines().removeIf(l -> l.getUid().equals(lineUid));
        if (!removed)
            return new Response<>("Item Not Found");
        if (order.getLines().isEmpty()) {
            staffOrderRepository.delete(order);
            return new Response<>(order);
        }
        return new Response<>(staffOrderRepository.save(order));
    }

    /** Hand everything the staff member has written to the supervisor. Returns how many orders went. */
    @Transactional
    public Response<Integer> send(BarStaff staff) {
        LocalDateTime now = LocalDateTime.now();
        int sent = 0;
        for (StaffOrder order : staffOrderRepository.findDraftsByStaff(staff.getUid(), branch())) {
            if (order.getLines().isEmpty()) {
                staffOrderRepository.delete(order);
                continue;
            }
            order.setStatus(StaffOrder.SENT);
            order.setSentAt(now);
            staffOrderRepository.save(order);
            sent++;
        }
        if (sent > 0)
            log.info("{} sent {} order(s) to the supervisor", staff.getUid(), sent);
        return new Response<>(sent);
    }

    /** What the supervisor still has to decide, oldest first. */
    public Response<List<StaffOrder>> pending() {
        Set<String> mine = myStores();
        Set<String> kept = keptStores();
        // A store keeper (not CEO / manager) sees the kundi of their stores and
        // their station roles only - Counter 1 with a cashier role sees no kitchen.
        Set<String> stations = mine.isEmpty() || overseer() ? null : keeperStations(mine);
        return new Response<>(forMyStation(staffOrderRepository.findPending(branch())).stream()
                .filter(o -> stations == null || o.getStation() == null || stations.contains(o.getStation()))
                .filter(o -> seesStore(o, mine, kept)).toList());
    }

    /** The stores the signed-in login keeps; empty when none (or not a user login). */
    private Set<String> myStores() {
        try {
            String userUid = LoggerUser.getUser().getUid();
            Set<String> out = new java.util.HashSet<>();
            storeKeeperRepository.findForUser(branch(), userUid).forEach(k -> out.add(k.getStoreLocationUid()));
            return out;
        } catch (RuntimeException notAUser) {
            return Set.of();
        }
    }

    /** The stations a keeper receives for: their stores' kundi and any station role they hold. */
    private Set<String> keeperStations(Set<String> mine) {
        Set<String> out = new java.util.HashSet<>();
        for (String uid : mine)
            storeLocationRepository.findInBranch(uid, branch())
                    .ifPresent(st -> out.add(com.midland.bar.Bar.StoreLocation.StoreLocationService.kundi(st)));
        String roles = OrderStation.mine();
        if (roles != null)
            out.addAll(java.util.List.of(roles.split(",")));
        return out;
    }

    /** Stores in the branch that have at least one keeper. */
    private Set<String> keptStores() {
        Set<String> out = new java.util.HashSet<>();
        storeKeeperRepository.findAllInBranch(branch()).forEach(k -> out.add(k.getStoreLocationUid()));
        return out;
    }

    /**
     * An order for a chosen store goes to that store's keepers only (owner,
     * 2026-12-07). Wider logins (manager, CEO - no station role) see every one;
     * a store nobody keeps is seen by every station, so nothing waits for ever.
     */
    private static boolean seesStore(StaffOrder o, Set<String> mine, Set<String> kept) {
        return seesStore(o.getStoreLocationUid(), !overseer(), mine, kept);
    }

    /** Wide roles that oversee every place's orders: ROOT, CEO, manager, supervisor, main office. */
    private static final Set<String> OVERSEERS = Set.of("ROOT", "CEO", "MANAGER", "SUPERVISOR", "DIRECTOR", "ADMIN", "OWNER");

    private static boolean overseer() {
        try {
            com.midland.bar.Uaa.Model.User u = LoggerUser.getUser();
            if (Boolean.TRUE.equals(u.getIsRoot()))
                return true;
            if (u.getRoles() == null)
                return false;
            for (var r : u.getRoles()) {
                if ((r.getCode() != null && OVERSEERS.contains(r.getCode().toUpperCase()))
                        || (r.getName() != null && OVERSEERS.contains(r.getName().toUpperCase())))
                    return true;
            }
            return false;
        } catch (RuntimeException notAUser) {
            return true;
        }
    }

    /**
     * Counter 1's keeper sees Counter 1's orders only (owner, 2026-12-08) -
     * whatever other role they hold (cashier...). Someone keeping no store
     * sees orders without a store and those of stores nobody keeps.
     * @param restricted not an overseer (CEO, manager, root see every one)
     */
    static boolean seesStore(String st, boolean restricted, Set<String> mine, Set<String> kept) {
        if (st == null || !restricted)
            return true;
        if (!mine.isEmpty())
            return mine.contains(st);
        return !kept.contains(st);
    }

    /** A COUNTER login sees counter orders only, a CHEF kitchen orders only; wider roles see all. */
    private static List<StaffOrder> forMyStation(List<StaffOrder> orders) {
        String mine = OrderStation.mine();
        return mine == null ? orders : orders.stream().filter(o -> OrderStation.sees(mine, o.getStation())).toList();
    }

    private static void requireMyStation(StaffOrder order) {
        if (!OrderStation.sees(OrderStation.mine(), order.getStation()))
            throw new BusinessException("Order on " + order.getSalesCode() + " is for the "
                    + OrderStation.placeName(order.getStation()));
    }

    /**
     * Where this item is received. A Biss, juice or shisha station nobody in
     * the branch holds would leave the order waiting for ever, so it goes to
     * the counter instead.
     */
    /** The station an item would go to in the signed-in branch, or null when it is not found. */
    public String stationOfItem(String serviceUid) {
        String branchUID = LoggerUser.getBranchUIDOrMain();
        BarServiceEntity service = serviceUid == null ? null : barServiceRepository.findBarServiceByUID(serviceUid, branchUID).orElse(null);
        return service == null ? null : stationFor(service, branchUID);
    }

    private String stationFor(BarServiceEntity service, String branchUID) {
        String station = OrderStation.forItem(service.getServiceName(), service.getCategory());
        if (OrderStation.COUNTER.equals(station) || OrderStation.CHEF.equals(station))
            return station;
        Integer holders = jdbcTemplate.queryForObject(
                "SELECT COUNT(DISTINCT u.uid) FROM users u"
                        + " JOIN user_roles ur ON ur.user_uid = u.uid"
                        + " JOIN roles r ON r.uid = ur.role_uid"
                        + " WHERE u.is_active = true AND COALESCE(u.is_blocked, false) = false"
                        + " AND (UPPER(r.code) = ? OR UPPER(r.name) = ?)"
                        + " AND (u.branch_uid = ? OR EXISTS (SELECT 1 FROM user_branches ub WHERE ub.user_uid = u.uid AND ub.branch_uid = ?))",
                Integer.class, station, station, branchUID, branchUID);
        if (holders != null && holders > 0)
            return station;
        log.info("{} is for the {} but nobody active in the branch holds the {} role - sent to the counter",
                service.getServiceName(), OrderStation.placeName(station), station);
        return OrderStation.COUNTER;
    }

    /**
     * Receive: the drinks may leave. The order becomes a sale on its bill -
     * stock, bill, split and the staff member's commission - through the same
     * code as any sale. If that refuses (not enough stock, bill already paid)
     * nothing changes and the supervisor sees why.
     */
    @Transactional
    public Response<StaffOrder> receive(String orderUid) {
        moneyLock.hold(com.midland.bar.Config.Security.LoggerUser.getBranchUIDOrMain()); // before any row lock - see MoneyLock
        StaffOrder order = staffOrderRepository.findForUpdate(orderUid, branch()).orElse(null);
        if (order == null)
            return new Response<>("Order Not Found");
        if (!StaffOrder.SENT.equals(order.getStatus()))
            return new Response<>("Order on " + order.getSalesCode() + " has already been " + order.getStatus().toLowerCase());
        requireMyStation(order);
        if (!seesStore(order, myStores(), keptStores()))
            throw new BusinessException("Oda ya " + order.getSalesCode() + " ni ya " + order.getStoreName());

        // A change: what came back goes off the bill first (back to the store, commission and all).
        for (StaffOrderLine line : order.getLines()) {
            if (line.getReturnOfSalesUid() == null)
                continue;
            Response<SalesOpened> off = barService.takeOffForExchange(line.getReturnOfSalesUid(), line.getQuantity(),
                    (order.getLines().stream().allMatch(l -> l.getReturnOfSalesUid() != null) ? "Rudisha: " : "Badilisho: ")
                            + (order.getExchangeNote() == null ? line.getServiceName() : order.getExchangeNote()));
            if (off.getData() == null)
                throw new BusinessException(off.getMessage());
        }

        SaleItemsDTO sale = new SaleItemsDTO();
        sale.setSalesOpenedUID(order.getSalesOpenedUid());
        List<SaleItemsDTO.Item> items = new ArrayList<>();
        for (StaffOrderLine line : order.getLines()) {
            if (line.getReturnOfSalesUid() != null)
                continue;
            SaleItemsDTO.Item item = new SaleItemsDTO.Item();
            item.setBarServiceUID(line.getBarServiceUid());
            item.setQuantity(line.getQuantity());
            items.add(item);
        }
        if (!items.isEmpty()) {
            sale.setItems(items);
            Response<SalesOpened> result = barService.addItemsToBill(sale);
            if (result.getData() == null)
                // Rolls the whole receive back and reaches the supervisor as the reason.
                throw new BusinessException(result.getMessage());
        }

        order.setStatus(StaffOrder.RECEIVED);
        order.setDecidedAt(LocalDateTime.now());
        order.setDecidedBy(LoggerUser.getEmail());
        log.info("{} received order on {} from {}", order.getDecidedBy(), order.getSalesCode(), order.getStaffName());
        return new Response<>(staffOrderRepository.save(order));
    }

    /** Reject: nothing goes on the bill; the staff member sees the reason. */
    @Transactional
    public Response<StaffOrder> reject(String orderUid, StaffOrderRejectDTO dto) {
        StaffOrder order = staffOrderRepository.findForUpdate(orderUid, branch()).orElse(null);
        if (order == null)
            return new Response<>("Order Not Found");
        if (!StaffOrder.SENT.equals(order.getStatus()))
            return new Response<>("Order on " + order.getSalesCode() + " has already been " + order.getStatus().toLowerCase());
        requireMyStation(order);
        if (!seesStore(order, myStores(), keptStores()))
            throw new BusinessException("Oda ya " + order.getSalesCode() + " ni ya " + order.getStoreName());
        order.setStatus(StaffOrder.REJECTED);
        order.setRejectReason(dto.getReason().trim());
        order.setDecidedAt(LocalDateTime.now());
        order.setDecidedBy(LoggerUser.getEmail());
        log.info("{} rejected order on {} from {}: {}", order.getDecidedBy(), order.getSalesCode(), order.getStaffName(), order.getRejectReason());
        return new Response<>(staffOrderRepository.save(order));
    }

    /** For Staff Sell: the orders to show on these bills - waiting, and recently rejected. */
    /**
     * An order written at Staff Sell with no internet. No supervisor could see
     * it then, so it went straight onto the bill on the device; now it does so
     * here - stock, split, the staff member's commission, at the time it was
     * written - and is kept RECEIVED and marked offline, for the supervisor to
     * look over. Sent twice, it is applied once.
     */
    @Transactional
    public Response<StaffOrder> recordOffline(com.midland.bar.Bar.Dto.StaffOfflineOrderDTO dto) {
        moneyLock.hold(com.midland.bar.Config.Security.LoggerUser.getBranchUIDOrMain()); // before any row lock - see MoneyLock
        Optional<String> done = offlineOps.alreadyApplied();
        if (done.isPresent())
            return staffOrderRepository.findById(done.get()).map(Response::new).orElseGet(() -> new Response<>("Order Not Found"));
        workShiftService.requireOpen();
        String branchUID = branch();
        SalesOpened bill = dto == null || dto.getSalesOpenedUID() == null ? null
                : salesOpenedRepository.findById(dto.getSalesOpenedUID()).filter(b -> branchUID.equals(b.getBranchUid())).orElse(null);
        if (bill == null)
            return new Response<>("Open Sale Not Found");
        com.midland.bar.Config.Security.StaffSession.requireOwnBill(bill);
        if (bill.getStaffUid() == null)
            return new Response<>("Bill " + bill.getSalesCode() + " is not a staff bill");
        if (dto.getItems() == null || dto.getItems().isEmpty())
            return new Response<>("Nothing on the order");

        LocalDateTime at = com.midland.bar.Utils.Offline.OfflineContext.now();
        StaffOrder order = new StaffOrder();
        order.setSalesOpenedUid(bill.getUid());
        order.setSalesCode(bill.getSalesCode());
        order.setStaffUid(bill.getStaffUid());
        order.setStaffCode(bill.getStaffCode());
        order.setStaffName(bill.getStaffName());
        order.setStatus(StaffOrder.RECEIVED);
        order.setOffline(true);
        order.setSentAt(at);
        order.setDecidedAt(at);
        order.setDecidedBy(LoggerUser.getEmail());
        SaleItemsDTO sale = new SaleItemsDTO();
        sale.setSalesOpenedUID(bill.getUid());
        List<SaleItemsDTO.Item> items = new ArrayList<>();
        java.util.Set<String> stations = new java.util.HashSet<>();
        for (com.midland.bar.Bar.Dto.StaffOfflineOrderDTO.Item it : dto.getItems()) {
            BarServiceEntity service = barServiceRepository.findBarServiceByUID(it.getBarServiceUID(), branchUID).orElse(null);
            if (service == null)
                return new Response<>("Service Not Found");
            stations.add(stationFor(service, branchUID));
            int qty = it.getQuantity() == null || it.getQuantity() < 1 ? 1 : it.getQuantity();
            StaffOrderLine line = new StaffOrderLine();
            line.setOrder(order);
            line.setBarServiceUid(service.getUid());
            line.setServiceName(service.getServiceName());
            line.setQuantity(qty);
            line.setUnitPrice(areaService.listPrice(service, bill == null ? null : bill.getAreaUid()));
            line.setServing(StaffOrderLine.serving(it.getServing()));
            order.getLines().add(line);
            SaleItemsDTO.Item item = new SaleItemsDTO.Item();
            item.setBarServiceUID(service.getUid());
            item.setQuantity(qty);
            items.add(item);
        }
        sale.setItems(items);
        order.setStation(stations.size() == 1 ? stations.iterator().next() : null);
        Response<SalesOpened> result = barService.addItemsToBill(sale);
        if (result.getData() == null)
            throw new BusinessException(result.getMessage());
        StaffOrder saved = staffOrderRepository.save(order);
        offlineOps.claim("STAFF_ORDER", saved.getUid());
        return new Response<>(saved);
    }

    /** Offline orders still to be looked over by the supervisor, oldest first. */
    public Response<List<StaffOrder>> offlineUnreviewed() {
        return new Response<>(forMyStation(staffOrderRepository.findOfflineUnreviewed(branch())));
    }

    /** The supervisor has looked an offline order over. */
    @Transactional
    public Response<StaffOrder> review(String orderUid) {
        StaffOrder order = staffOrderRepository.findById(orderUid).filter(o -> branch().equals(o.getBranchUid())).orElse(null);
        if (order == null || !Boolean.TRUE.equals(order.getOffline()))
            return new Response<>("Order Not Found");
        order.setReviewedBy(LoggerUser.getEmail());
        order.setReviewedAt(LocalDateTime.now());
        return new Response<>(staffOrderRepository.save(order));
    }

    public List<StaffOrder> shownOn(Collection<String> billUids) {
        if (billUids.isEmpty())
            return List.of();
        return staffOrderRepository.findShownOnBills(billUids, branch(), LocalDateTime.now().minusHours(REJECTED_SHOWN_HOURS));
    }

    private static String branch() {
        return LoggerUser.getBranchUIDOrMain();
    }

    /** Message the screens recognise: the staff member's bills are with the cashier. */
    public static final String HANDOVER_SENT = "HANDOVER_SENT";

    /**
     * Once a staff member has sent their handover their bills are frozen -
     * no new bill, nothing added, changed or taken off - until the cashier
     * has received it (the bills paid). Otherwise what the cashier counts
     * would no longer match what was sent.
     */
    public void requireNoHandoverSent(String staffUid) {
        if (staffUid != null && salesOpenedRepository.handoverWaiting(staffUid, branch()))
            throw new com.midland.bar.Utils.Exceptions.BusinessException(HANDOVER_SENT);
    }
}
