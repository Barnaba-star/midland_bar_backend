package com.midland.bar.Bar.Table;

import com.midland.bar.Bar.Repository.BarServiceRepository;
import com.midland.bar.Config.Security.LoggerUser;
import com.midland.bar.Setting.Repository.BranchRepository;
import com.midland.bar.Utils.Responses.Response;
import com.midland.bar.Utils.Responses.ResponseList;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.util.*;

/** Tables and their QR cards (POS Setting), and the customers' window behind each card. */
@Slf4j
@Service
@RequiredArgsConstructor
public class BarTableService {

    /** No 0/O, 1/I/L - a token may be read aloud or typed off a damaged card. */
    private static final String ALPHABET = "23456789ABCDEFGHJKMNPQRSTUVWXYZ";
    private static final int TOKEN_LENGTH = 10;
    public static final int MAX_TABLES = 300;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final BarTableRepository tableRepository;
    private final com.midland.bar.Bar.Area.AreaService areaService;
    private final BarServiceRepository barServiceRepository;
    private final BranchRepository branchRepository;
    private final com.midland.bar.Bar.Service.PriceRuleService priceRuleService;
    private final BarTableInfoRepository infoRepository;
    private final BillQrService billQrService;
    private final jakarta.persistence.EntityManager em;

    /**
     * The customers' window, kept 60 s per token: a whole table scanning at
     * once, or a customer scrolling back, is answered without the database.
     * Any change to the tables clears it; a price change shows within a minute.
     */
    private static final long VIEW_TTL_MS = 60_000;
    private final java.util.concurrent.ConcurrentHashMap<String, Map.Entry<Long, Map<String, Object>>> viewCache = new java.util.concurrent.ConcurrentHashMap<>();

    public ResponseList<BarTable> list() {
        return new ResponseList<>(tableRepository.findAllInBranch(LoggerUser.getBranchUIDOrMain()));
    }

    /**
     * The branch has this many tables: missing ones are added as "Meza n",
     * extra ones (the highest numbers) are removed - their cards stop working.
     */
    @Transactional
    public ResponseList<BarTable> setCount(Integer count) {
        if (count == null || count < 0 || count > MAX_TABLES)
            return new ResponseList<>(null, "Number of tables must be between 0 and " + MAX_TABLES);
        String branch = LoggerUser.getBranchUIDOrMain();
        List<BarTable> tables = new ArrayList<>(tableRepository.findAllInBranch(branch));
        int highest = tables.stream().mapToInt(BarTable::getNumber).max().orElse(0);
        while (tables.size() < count) {
            BarTable t = new BarTable();
            t.setNumber(++highest);
            t.setName("Meza " + highest);
            t.setToken(newToken());
            tables.add(tableRepository.save(t));
        }
        tables.sort(Comparator.comparing(BarTable::getNumber));
        while (tables.size() > count) {
            BarTable last = tables.remove(tables.size() - 1);
            last.delete();
            tableRepository.save(last);
        }
        viewCache.clear();
        log.info("{} set {} tables in branch {}", LoggerUser.getEmail(), count, branch);
        return new ResponseList<>(tables);
    }

    @Transactional
    public Response<BarTable> rename(String uid, String name) {
        String n = name == null ? "" : name.trim();
        if (n.isEmpty() || n.length() > 40)
            return new Response<>("A table name is 1 to 40 characters");
        BarTable t = tableRepository.findInBranch(uid, LoggerUser.getBranchUIDOrMain()).orElse(null);
        if (t == null)
            return new Response<>("Table Not Found");
        t.setName(n);
        viewCache.clear();
        return new Response<>(tableRepository.save(t));
    }

    /** A new secret for one table: its old card stops working, print a new one. */
    @Transactional
    public Response<BarTable> newCard(String uid) {
        BarTable t = tableRepository.findInBranch(uid, LoggerUser.getBranchUIDOrMain()).orElse(null);
        if (t == null)
            return new Response<>("Table Not Found");
        t.setToken(newToken());
        viewCache.clear();
        log.info("{} gave {} a new QR card", LoggerUser.getEmail(), t.getName());
        return new Response<>(tableRepository.save(t));
    }

    /**
     * What a customer's phone sees after scanning a table's card: the bar,
     * the table and the menu with prices. No login - the token is the key,
     * and it unlocks only this read-only view.
     */
    @Transactional(readOnly = true)
    /**
     * The waiters a customer can call by name and photo (owner, 2026-11-12):
     * those with a bill opened since yesterday in this branch - who is working
     * tonight, without a roster.
     */
    /**
     * Waiters at work: those who pressed "Naanza zamu" (owner, 2026-12-05);
     * one who never used the button counts by a bill since yesterday, as
     * before; one who pressed "Namaliza zamu" is off.
     */
    List<Map<String, Object>> waitersOnDuty(String branchUid) {
        Set<String> withBills = new HashSet<>(em.createQuery(
                        "SELECT DISTINCT s.staffUid FROM SalesOpened s WHERE s.branchUid = :branch"
                                + " AND s.staffUid IS NOT NULL AND s.createdAt >= :from", String.class)
                .setParameter("branch", branchUid)
                .setParameter("from", java.time.LocalDate.now().minusDays(1))
                .getResultList());
        List<Map<String, Object>> out = new ArrayList<>();
        em.createQuery("SELECT b FROM BarStaff b WHERE b.branchUid = :branch AND b.isActive = true"
                                + " AND (b.onDuty = true OR (b.onDuty IS NULL AND b.uid IN :uids))",
                        com.midland.bar.Bar.Model.BarStaff.class)
                .setParameter("uids", withBills.isEmpty() ? List.of("-") : withBills).setParameter("branch", branchUid)
                .getResultList().forEach(b -> {
                    Map<String, Object> w = new LinkedHashMap<>();
                    w.put("uid", b.getUid());
                    w.put("name", com.midland.bar.Bar.Service.StaffSellService.publicName(b));
                    w.put("photo", b.getPhoto() == null ? null : "/public/staffPhoto/" + b.getPhoto());
                    out.add(w);
                });
        out.sort(java.util.Comparator.comparing(m -> String.valueOf(m.get("name"))));
        return out;
    }

    /** The one waiter who opened the bill (even off zamu - the bill is still theirs); none for a till bill. */
    List<Map<String, Object>> waiterOfBill(String staffUid) {
        if (staffUid == null)
            return List.of();
        var b = em.find(com.midland.bar.Bar.Model.BarStaff.class, staffUid);
        if (b == null || Boolean.FALSE.equals(b.getIsActive()))
            return List.of();
        Map<String, Object> w = new LinkedHashMap<>();
        w.put("uid", b.getUid());
        w.put("name", com.midland.bar.Bar.Service.StaffSellService.publicName(b));
        w.put("photo", b.getPhoto() == null ? null : "/public/staffPhoto/" + b.getPhoto());
        // Their profile: all their pictures, up to five (owner, 2026-12-07).
        w.put("photos", com.midland.bar.Bar.StaffPhoto.StaffPhotoController.urls(b.photoList()));
        // Follow them (owner, 2026-12-07).
        w.put("instagram", b.getInstagram());
        w.put("tiktok", b.getTiktok());
        w.put("facebook", b.getFacebook());
        return List.of(w);
    }

    /** The waiter's name for customers: their nickname if set (owner, 2026-12-07), else the name given. */
    public String shownName(String staffUid, String fallback) {
        if (staffUid == null)
            return fallback;
        var b = em.find(com.midland.bar.Bar.Model.BarStaff.class, staffUid);
        return b == null ? fallback : com.midland.bar.Bar.Service.StaffSellService.publicName(b);
    }

    /** A waiter's zamu for the customers: true at work, false off, null never set. */
    public Boolean dutyOf(String staffUid) {
        if (staffUid == null)
            return null;
        var b = em.find(com.midland.bar.Bar.Model.BarStaff.class, staffUid);
        return b == null ? null : b.getOnDuty();
    }

    public Response<Map<String, Object>> customerView(String token) {
        String key = token == null ? "" : token.trim().toUpperCase();
        if (key.length() != TOKEN_LENGTH && key.length() != BillQrService.TOKEN_LENGTH)
            return new Response<>("TABLE_NOT_FOUND");
        Map.Entry<Long, Map<String, Object>> cached = viewCache.get(key);
        if (cached != null && cached.getKey() > System.currentTimeMillis())
            return new Response<>(cached.getValue());
        // A bill's own QR: the same window, for that bill only (owner, 2026-11-10).
        var bill = key.length() == BillQrService.TOKEN_LENGTH ? billQrService.billFor(key).orElse(null) : null;
        BarTable t = bill != null ? BillQrService.asTable(bill, key) : tableRepository.findByToken(key).orElse(null);
        if (t == null)
            return new Response<>("TABLE_NOT_FOUND");
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("tableName", t.getName());
        // The area's prices (VIP...): the bill's own area, else the table's.
        String areaUid = bill != null ? bill.getAreaUid() : t.getAreaUid();
        if (bill != null && bill.getAreaName() != null)
            view.put("areaName", bill.getAreaName());
        else if (areaUid != null)
            areaService.listIn(t.getBranchUid()).stream().filter(a -> a.getUid().equals(areaUid)).findFirst()
                    .ifPresent(a -> view.put("areaName", a.getName()));
        view.put("tableNumber", t.getNumber());
        if (bill != null) {
            Map<String, Object> b = new LinkedHashMap<>();
            b.put("code", bill.getSalesCode());
            b.put("staffName", shownName(bill.getStaffUid(), bill.getStaffName()));
            b.put("staffOnDuty", dutyOf(bill.getStaffUid()));
            b.put("open", "PENDING".equals(bill.getPaymentStatus()));
            view.put("bill", b);
        }
        branchRepository.findById(t.getBranchUid()).ifPresent(b -> view.put("branchName", b.getBranchName()));
        List<Map<String, Object>> menu = new ArrayList<>();
        var all = barServiceRepository.findAllBarServiceList(t.getBranchUid(), 0);
        // Units on hand of everything in the branch, for "Kimeisha" (sold out).
        Map<String, Integer> onHand = new HashMap<>();
        all.forEach(s -> onHand.put(s.getUid(), s.getStockQuantity() == null ? 0 : s.getStockQuantity()));
        List<com.midland.bar.Bar.Projection.BarProjection> sellable = new ArrayList<>();
        all.forEach(s -> {
            if ("STOCK_ITEM".equals(s.getKind()) || s.getPrice() == null || s.getPrice() <= 0)
                return;
            if (s.getStatus() != null && !"active".equalsIgnoreCase(s.getStatus()))
                return;
            sellable.add(s);
        });
        // Offers running now (Happy hour etc.) - the same pricing a sale uses, for one unit.
        Map<String, com.midland.bar.Bar.Model.BarServiceEntity> entities = new HashMap<>();
        barServiceRepository.findAllById(sellable.stream().map(com.midland.bar.Bar.Projection.BarProjection::getUid).toList())
                .forEach(e -> entities.put(e.getUid(), e));
        java.time.LocalDateTime now = java.time.LocalDateTime.now();
        for (var s : sellable) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("uid", s.getUid());
            item.put("name", s.getServiceName());
            var ent = entities.get(s.getUid());
            int listPrice = ent == null ? s.getPrice() : areaService.listPrice(ent, areaUid);
            item.put("price", listPrice);
            item.put("category", s.getCategory());
            item.put("description", s.getDescription());
            item.put("available", available(s, onHand));
            var e = entities.get(s.getUid());
            if (e != null) {
                try {
                    var p = priceRuleService.price(e, 1, now, null, areaUid);
                    if (p.unitPrice() < listPrice) {
                        item.put("offerPrice", p.unitPrice());
                        item.put("offerName", p.ruleName());
                    }
                } catch (Exception ex) {
                    log.debug("no offer price for {}: {}", s.getServiceName(), ex.getMessage());
                }
            }
            menu.add(item);
        }
        view.put("menu", menu);
        infoRepository.findInBranch(t.getBranchUid()).ifPresent(i -> {
            Map<String, Object> info = new LinkedHashMap<>();
            info.put("wifiName", i.getWifiName());
            info.put("wifiPassword", i.getWifiPassword());
            info.put("hours", i.getHours());
            info.put("phone", i.getPhone());
            info.put("note", i.getNote());
            info.put("payMpesa", i.getPayMpesa());
            info.put("payTigo", i.getPayTigo());
            info.put("payAirtel", i.getPayAirtel());
            info.put("payHalo", i.getPayHalo());
            info.put("payBank", i.getPayBank());
            view.put("info", info);
        });
        // A bill's QR shows only the waiter whose bill it is; the table's QR all at work (owner, 2026-12-07).
        view.put("waiters", bill != null ? waiterOfBill(bill.getStaffUid()) : waitersOnDuty(t.getBranchUid()));
        if (viewCache.size() > 2000)
            viewCache.clear();
        viewCache.put(key, Map.entry(System.currentTimeMillis() + VIEW_TTL_MS, view));
        return new Response<>(view);
    }

    /** Info or prices changed: customers see it on their next load. */
    public void forgetViews() {
        viewCache.clear();
    }

    /** Can one be sold right now - the same stock rule a sale applies (BarService.addItemsToBill). */
    static boolean available(com.midland.bar.Bar.Projection.BarProjection s, Map<String, Integer> onHand) {
        if (s.getStockSourceUid() != null) {
            int perSale = s.getUnitsPerSale() == null || s.getUnitsPerSale() < 1 ? 1 : s.getUnitsPerSale();
            if (onHand.getOrDefault(s.getStockSourceUid(), 0) < perSale)
                return false;
            for (var in : com.midland.bar.Bar.Service.Ingredients.parse(s.getExtraIngredients()))
                if (onHand.getOrDefault(in.uid(), 0) < Math.max(1, in.units()))
                    return false;
            return true;
        }
        if (Boolean.TRUE.equals(s.getTrackStock()))
            return s.getStockQuantity() != null && s.getStockQuantity() >= 1;
        return true;
    }

    private String newToken() {
        for (int tries = 0; tries < 20; tries++) {
            StringBuilder sb = new StringBuilder(TOKEN_LENGTH);
            for (int i = 0; i < TOKEN_LENGTH; i++)
                sb.append(ALPHABET.charAt(RANDOM.nextInt(ALPHABET.length())));
            String token = sb.toString();
            if (tableRepository.countToken(token) == 0)
                return token;
        }
        throw new IllegalStateException("Could not find a free table token");
    }
}
