package com.midland.bar.Bar.StoreLocation;

import com.midland.bar.Config.Security.LoggerUser;
import com.midland.bar.Utils.Responses.Response;
import com.midland.bar.Utils.Responses.ResponseList;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.midland.bar.Bar.Model.BarServiceEntity;
import com.midland.bar.Bar.Repository.BarServiceRepository;

import java.util.*;

/** Setting > Zaidi > Store: the branch's stores, Main Store first and always there (owner, 2026-12-05). */
@Service
@RequiredArgsConstructor
@Slf4j
public class StoreLocationService {

    public static final String MAIN = "Main Store";
    private static final int MAX = 30;

    private final StoreLocationRepository repository;
    private final StoreLocationStockRepository stockRepository;
    private final BarServiceRepository barServiceRepository;
    private final org.springframework.jdbc.core.JdbcTemplate jdbc;
    private final StoreKeeperRepository keeperRepository;
    private final com.midland.bar.Uaa.Repository.UserRepository userRepository;
    private final StoreLocationMoveRepository moveRepository;

    private static String branch() {
        return LoggerUser.getBranchUIDOrMain();
    }

    /** The branch's stores; Main Store is made the first time they are asked for. */
    @Transactional
    public ResponseList<StoreLocation> list() {
        String b = branch();
        List<StoreLocation> all = repository.findAllInBranch(b);
        if (all.stream().noneMatch(s -> Boolean.TRUE.equals(s.getMainStore()))) {
            StoreLocation main = new StoreLocation();
            main.setName(MAIN);
            main.setMainStore(true);
            main.setSortOrder(0);
            main.setDescription("Store kuu ya branch");
            repository.save(main);
            all = repository.findAllInBranch(b);
        }
        return new ResponseList<>(all);
    }

    @Transactional
    public Response<StoreLocation> save(String uid, Map<String, String> body) {
        String b = branch();
        String name = clean(body.get("name"));
        if (name == null || name.length() < 2)
            return new Response<>("Andika jina la store (mfano Stoo ya Bar, Freezer)");
        if (name.length() > 60)
            return new Response<>("Jina la store ni refu mno");
        List<StoreLocation> all = repository.findAllInBranch(b);
        for (StoreLocation s : all)
            if (s.getName().equalsIgnoreCase(name) && !s.getUid().equals(uid))
                return new Response<>("Store " + name + " ipo tayari");
        StoreLocation store;
        if (uid == null) {
            if (all.size() >= MAX)
                return new Response<>("Store zisizidi " + MAX);
            store = new StoreLocation();
            store.setSortOrder(all.size() + 1);
        } else {
            store = repository.findInBranch(uid, b).orElse(null);
            if (store == null)
                return new Response<>("Store haipo");
        }
        store.setName(name);
        String kundi = clean(body.get("station"));
        if (kundi != null) {
            kundi = kundi.toUpperCase();
            if (!com.midland.bar.Bar.Service.OrderStation.STATIONS.contains(kundi))
                return new Response<>("Chagua kundi la store (Counter, Shisha, Pool, Jikoni, Juisi, Biss)");
            store.setStation(kundi);
        } else if (store.getStation() == null) {
            store.setStation(com.midland.bar.Bar.Service.OrderStation.COUNTER);
        }
        store.setPlace(cut(clean(body.get("place")), 120));
        store.setDescription(cut(clean(body.get("description")), 255));
        StoreLocation saved = repository.save(store);
        log.info("{} saved store {} ({})", LoggerUser.getEmail(), name, saved.getUid());
        return new Response<>(saved);
    }

    @Transactional
    public Response<Boolean> remove(String uid) {
        StoreLocation store = repository.findInBranch(uid, branch()).orElse(null);
        if (store == null)
            return new Response<>("Store haipo");
        if (Boolean.TRUE.equals(store.getMainStore()))
            return new Response<>("Main Store haifutwi - ndiyo store ya kawaida ya branch");
        store.setIsActive(false);
        repository.save(store);
        for (StoreLocationStock r : stockRepository.findAllInBranch(branch()))
            if (uid.equals(r.getStoreLocationUid()))
                move(uid, r.getServiceUid(), StoreLocationMove.BACK, -(r.getQuantity() == null ? 0 : r.getQuantity()));
        // What it held goes back to Main Store.
        jdbc.update("UPDATE store_location_stock SET is_active = false WHERE store_location_uid = ?", uid);
        // Its keepers no longer hold it.
        jdbc.update("UPDATE store_keepers SET is_active = false WHERE store_location_uid = ?", uid);
        log.info("{} removed store {}", LoggerUser.getEmail(), store.getName());
        return new Response<>(true);
    }

    // ---- Kabidhi store: users given stores (Setting > Watumiaji) ---------------

    /** Every user of the branch with a store: userUid -> [{uid, name}] of the stores they hold. */
    public Response<Map<String, List<Map<String, Object>>>> keepers() {
        Map<String, StoreLocation> stores = new HashMap<>();
        list().getData().forEach(st -> stores.put(st.getUid(), st));
        Map<String, List<Map<String, Object>>> out = new LinkedHashMap<>();
        for (StoreKeeper k : keeperRepository.findAllInBranch(branch())) {
            StoreLocation st = stores.get(k.getStoreLocationUid());
            if (st == null)
                continue;
            out.computeIfAbsent(k.getUserUid(), x -> new ArrayList<>()).add(Map.of("uid", st.getUid(), "name", st.getName()));
        }
        return new Response<>(out);
    }

    /** The stores a user of this branch looks after, all at once (an empty list takes them all away). */
    @Transactional
    public Response<List<Map<String, Object>>> setKeeper(String userUid, List<String> storeUids) {
        String b = branch();
        com.midland.bar.Uaa.Model.User user = userUid == null ? null : userRepository.findById(userUid).orElse(null);
        if (user == null || user.getBranch() == null || !b.equals(user.getBranch().getUid()))
            return new Response<>("Mtumiaji hayupo kwenye branch hii");
        Map<String, StoreLocation> stores = new HashMap<>();
        list().getData().forEach(st -> stores.put(st.getUid(), st));
        Set<String> want = new LinkedHashSet<>();
        for (String s : storeUids == null ? List.<String>of() : storeUids) {
            if (!stores.containsKey(s))
                return new Response<>("Store haipo");
            want.add(s);
        }
        for (StoreKeeper k : keeperRepository.findForUser(b, userUid)) {
            if (!want.remove(k.getStoreLocationUid())) {
                k.setIsActive(false);
                keeperRepository.save(k);
            }
        }
        for (String s : want) {
            StoreKeeper k = new StoreKeeper();
            k.setUserUid(userUid);
            k.setStoreLocationUid(s);
            keeperRepository.save(k);
        }
        List<Map<String, Object>> held = new ArrayList<>();
        for (StoreKeeper k : keeperRepository.findForUser(b, userUid)) {
            StoreLocation st = stores.get(k.getStoreLocationUid());
            if (st != null)
                held.add(Map.of("uid", st.getUid(), "name", st.getName()));
        }
        log.info("{} gave user {} the stores {}", LoggerUser.getEmail(), user.getUsername(), held);
        return new Response<>(held);
    }

    // ---- Oda: what a keeper gives out comes out of their store ------------------

    /**
     * Units of an item given out (an order served, a sale) by the signed-in
     * user (owner, 2026-12-05). A user with no store given sells from the
     * whole stock, as before. A store keeper (COUNTER, CHEF, POOL...) sells
     * only from the stores they were given: when those hold fewer than asked,
     * the sale is refused so they get stock added to their store. Their
     * stores other than Main go down first; Main Store (the total minus the
     * others, no row) gives the rest only when it is one of theirs.
     *
     * @param onHandBefore the item's whole stock before this sale
     */
    public void takeForSignedInUser(String itemUid, String itemName, int units, int onHandBefore) {
        if (units <= 0 || itemUid == null)
            return;
        String userUid;
        try {
            userUid = LoggerUser.getUser().getUid();
        } catch (RuntimeException notAUser) {
            return; // a waiter's code session or the system: the whole stock
        }
        String b = branch();
        List<StoreKeeper> mine = keeperRepository.findForUser(b, userUid);
        if (mine.isEmpty())
            return;
        Map<String, StoreLocation> live = new HashMap<>();
        repository.findAllInBranch(b).forEach(st -> live.put(st.getUid(), st));
        Set<String> theirs = new LinkedHashSet<>();
        boolean holdsMain = false;
        for (StoreKeeper k : mine) {
            StoreLocation st = live.get(k.getStoreLocationUid());
            if (st == null)
                continue;
            theirs.add(st.getUid());
            holdsMain |= Boolean.TRUE.equals(st.getMainStore());
        }
        if (theirs.isEmpty())
            return;
        List<StoreLocationStock> rows = stockRepository.findForService(b, itemUid);
        int others = 0, inTheirs = 0;
        for (StoreLocationStock r : rows) {
            if (!live.containsKey(r.getStoreLocationUid()))
                continue;
            int q = r.getQuantity() == null ? 0 : r.getQuantity();
            others += q;
            if (theirs.contains(r.getStoreLocationUid()))
                inTheirs += q;
        }
        int mainShare = Math.max(0, onHandBefore - others);
        int available = inTheirs + (holdsMain ? mainShare : 0);
        // A sale made offline already happened: taken anyway, as far as it goes.
        if (available < units && !com.midland.bar.Utils.Offline.OfflineContext.isReplay()) {
            String names = theirs.stream().map(u -> live.get(u).getName()).reduce((x, y) -> x + ", " + y).orElse("");
            throw new com.midland.bar.Utils.Exceptions.BusinessException(
                    "Stock haitoshi kwenye " + names + ": " + (itemName == null ? "bidhaa hii" : itemName)
                            + " zipo " + available + ", zinahitajika " + units + " - ongezewa stock kwenye store yako");
        }
        int left = units;
        for (StoreLocationStock r : rows) {
            if (left <= 0)
                break;
            if (!theirs.contains(r.getStoreLocationUid()))
                continue;
            int have = r.getQuantity() == null ? 0 : r.getQuantity();
            if (have <= 0)
                continue;
            int take = Math.min(have, left);
            r.setQuantity(have - take);
            stockRepository.save(r);
            move(r.getStoreLocationUid(), itemUid, StoreLocationMove.SOLD, -take);
            left -= take;
        }
    }

    /** What the signed-in keeper's stores hold: their names and item uid -> units. Null when they keep no store. */
    public record KeeperStock(List<String> stores, Map<String, Integer> units, Set<String> placed, boolean holdsMain) {}

    @Transactional(readOnly = true)
    public KeeperStock stockOfSignedInKeeper(Collection<BarServiceEntity> items) {
        String userUid;
        try {
            userUid = LoggerUser.getUser().getUid();
        } catch (RuntimeException notAUser) {
            return null;
        }
        String b = branch();
        Map<String, StoreLocation> live = new HashMap<>();
        repository.findAllInBranch(b).forEach(st -> live.put(st.getUid(), st));
        Set<String> theirs = new LinkedHashSet<>();
        boolean holdsMain = false;
        for (StoreKeeper k : keeperRepository.findForUser(b, userUid)) {
            StoreLocation st = live.get(k.getStoreLocationUid());
            if (st == null)
                continue;
            theirs.add(st.getUid());
            holdsMain |= Boolean.TRUE.equals(st.getMainStore());
        }
        if (theirs.isEmpty())
            return null;
        Map<String, Integer> others = new HashMap<>(), mine = new HashMap<>();
        Set<String> placed = new HashSet<>();
        for (StoreLocationStock r : stockRepository.findAllInBranch(b)) {
            if (!live.containsKey(r.getStoreLocationUid()))
                continue;
            int q = r.getQuantity() == null ? 0 : r.getQuantity();
            others.merge(r.getServiceUid(), q, Integer::sum);
            if (theirs.contains(r.getStoreLocationUid())) {
                mine.merge(r.getServiceUid(), q, Integer::sum);
                placed.add(r.getServiceUid());
            }
        }
        Map<String, Integer> out = new HashMap<>();
        for (BarServiceEntity it : items) {
            int total = Math.max(0, it.getStockQuantity() == null ? 0 : it.getStockQuantity());
            int q = mine.getOrDefault(it.getUid(), 0) + (holdsMain ? Math.max(0, total - others.getOrDefault(it.getUid(), 0)) : 0);
            out.put(it.getUid(), q);
        }
        List<String> names = theirs.stream().map(u -> live.get(u).getName()).toList();
        return new KeeperStock(names, out, placed, holdsMain);
    }

    /**
     * A confirmed handover's correction in the keeper's own stores (owner,
     * 2026-12-05): fewer found - their stores other than Main go down first
     * (the rest is Main's, already out of the total); more found - it lands in
     * their first store other than Main, or Main when Main is all they keep.
     */
    @Transactional
    public void correctKeeperStores(String userUid, String itemUid, int change) {
        if (change == 0 || userUid == null)
            return;
        String b = branch();
        Map<String, StoreLocation> live = new HashMap<>();
        repository.findAllInBranch(b).forEach(st -> live.put(st.getUid(), st));
        List<String> theirs = new ArrayList<>();
        for (StoreKeeper k : keeperRepository.findForUser(b, userUid)) {
            StoreLocation st = live.get(k.getStoreLocationUid());
            if (st != null && !Boolean.TRUE.equals(st.getMainStore()))
                theirs.add(st.getUid());
        }
        if (theirs.isEmpty())
            return;
        List<StoreLocationStock> rows = stockRepository.findForService(b, itemUid);
        if (change < 0) {
            int left = -change;
            for (StoreLocationStock r : rows) {
                if (left <= 0)
                    break;
                if (!theirs.contains(r.getStoreLocationUid()))
                    continue;
                int have = r.getQuantity() == null ? 0 : r.getQuantity();
                int take = Math.min(have, left);
                if (take <= 0)
                    continue;
                r.setQuantity(have - take);
                stockRepository.save(r);
                move(r.getStoreLocationUid(), itemUid, StoreLocationMove.COUNT, -take);
                left -= take;
            }
            return;
        }
        String target = theirs.get(0);
        StoreLocationStock row = rows.stream().filter(r -> target.equals(r.getStoreLocationUid())).findFirst().orElse(null);
        if (row == null) {
            row = new StoreLocationStock();
            row.setStoreLocationUid(target);
            row.setServiceUid(itemUid);
            row.setQuantity(0);
        }
        row.setQuantity((row.getQuantity() == null ? 0 : row.getQuantity()) + change);
        stockRepository.save(row);
        move(target, itemUid, StoreLocationMove.COUNT, change);
    }

    // ---- Gawa mzigo: an item's stock split over the stores --------------------

    /** A store's kundi: its station, COUNTER when not set. */
    public static String kundi(StoreLocation s) {
        return s.getStation() == null || s.getStation().isBlank() ? com.midland.bar.Bar.Service.OrderStation.COUNTER : s.getStation();
    }

    /**
     * For a waiter choosing where an order goes: the stores of the item's kundi
     * (station) only - two counters, two shisha, two pool tables (owner,
     * 2026-12-08) - each with its keepers and, for the counter, what it holds.
     * Fewer than two and the waiter is not asked.
     */
    @Transactional
    public Response<List<Map<String, Object>>> storesForOrder(String serviceUid, String station) {
        BarServiceEntity asked = serviceUid == null || serviceUid.isBlank() ? null : item(serviceUid);
        String kundi = station == null ? com.midland.bar.Bar.Service.OrderStation.COUNTER : station;
        List<StoreLocation> stores = list().getData().stream().filter(s -> kundi.equals(kundi(s))).toList();
        Map<String, Integer> qty = new HashMap<>();
        if (asked != null && com.midland.bar.Bar.Service.OrderStation.COUNTER.equals(kundi)) {
            Object rows = split(serviceUid).getData().get("stores");
            if (rows instanceof List<?> l)
                for (Object o : l)
                    if (o instanceof Map<?, ?> m)
                        qty.put(String.valueOf(m.get("uid")), ((Number) m.get("quantity")).intValue());
        }
        Map<String, Integer> keepers = new HashMap<>();
        keeperRepository.findAllInBranch(branch()).forEach(k -> keepers.merge(k.getStoreLocationUid(), 1, Integer::sum));
        List<Map<String, Object>> out = new ArrayList<>();
        for (StoreLocation st : stores) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("uid", st.getUid());
            row.put("name", st.getName());
            row.put("mainStore", Boolean.TRUE.equals(st.getMainStore()));
            row.put("station", kundi);
            row.put("keepers", keepers.getOrDefault(st.getUid(), 0));
            if (qty.containsKey(st.getUid()))
                row.put("quantity", qty.get(st.getUid()));
            out.add(row);
        }
        return new Response<>(out);
    }

    /**
     * Where an item's stock sits: its total (stockQuantity) and each store's
     * share; Main Store holds what the others do not (never below 0 shown).
     */
    @Transactional
    public Response<Map<String, Object>> split(String serviceUid) {
        BarServiceEntity item = item(serviceUid);
        if (item == null)
            return new Response<>("Bidhaa haipo");
        int total = Math.max(0, item.getStockQuantity() == null ? 0 : item.getStockQuantity());
        Map<String, Integer> held = new HashMap<>();
        for (StoreLocationStock r : stockRepository.findForService(branch(), serviceUid))
            held.merge(r.getStoreLocationUid(), r.getQuantity() == null ? 0 : r.getQuantity(), Integer::sum);
        List<StoreLocation> stores = list().getData();
        Set<String> live = new HashSet<>();
        stores.forEach(st -> live.add(st.getUid()));
        int others = held.entrySet().stream().filter(e -> live.contains(e.getKey())).mapToInt(Map.Entry::getValue).sum();
        List<Map<String, Object>> rows = new ArrayList<>();
        for (StoreLocation st : stores) {
            boolean main = Boolean.TRUE.equals(st.getMainStore());
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("uid", st.getUid());
            row.put("name", st.getName());
            row.put("mainStore", main);
            row.put("quantity", main ? Math.max(0, total - others) : held.getOrDefault(st.getUid(), 0));
            rows.add(row);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("serviceUid", item.getUid());
        out.put("name", item.getServiceName());
        out.put("total", total);
        out.put("unit", item.getUnit());
        out.put("packUnit", item.getPackUnit());
        out.put("unitsPerPack", item.getUnitsPerPack());
        out.put("stores", rows);
        return new Response<>(out);
    }

    /**
     * Gawa: {storeUid: quantity} for the stores other than Main Store (a store
     * left out keeps nothing); together they may not pass the item's total.
     * The rest stays in Main Store.
     */
    @Transactional
    public Response<Map<String, Object>> setSplit(String serviceUid, Map<String, Integer> body) {
        BarServiceEntity item = item(serviceUid);
        if (item == null)
            return new Response<>("Bidhaa haipo");
        String b = branch();
        Map<String, StoreLocation> stores = new HashMap<>();
        list().getData().forEach(st -> stores.put(st.getUid(), st));
        Map<String, Integer> want = new LinkedHashMap<>();
        int sum = 0;
        for (Map.Entry<String, Integer> e : (body == null ? Map.<String, Integer>of() : body).entrySet()) {
            StoreLocation st = stores.get(e.getKey());
            if (st == null)
                return new Response<>("Store haipo");
            if (Boolean.TRUE.equals(st.getMainStore()))
                continue; // Main Store gets what is left
            int q = e.getValue() == null ? 0 : e.getValue();
            if (q < 0)
                return new Response<>("Kiasi cha " + st.getName() + " hakiwezi kuwa chini ya sifuri");
            if (q > 0)
                want.put(st.getUid(), q);
            sum += q;
        }
        int total = Math.max(0, item.getStockQuantity() == null ? 0 : item.getStockQuantity());
        if (sum > total)
            return new Response<>("Umegawa " + sum + " lakini " + item.getServiceName() + " zipo " + total + " tu");
        for (StoreLocationStock r : stockRepository.findForService(b, serviceUid)) {
            Integer q = want.remove(r.getStoreLocationUid());
            int was = r.getQuantity() == null ? 0 : r.getQuantity();
            if (q == null) {
                r.setIsActive(false);
            } else {
                r.setQuantity(q);
            }
            stockRepository.save(r);
            int change = (q == null ? 0 : q) - was;
            move(r.getStoreLocationUid(), serviceUid, change > 0 ? StoreLocationMove.GIVEN : StoreLocationMove.BACK, change);
        }
        for (Map.Entry<String, Integer> e : want.entrySet()) {
            move(e.getKey(), serviceUid, StoreLocationMove.GIVEN, e.getValue());
            StoreLocationStock r = new StoreLocationStock();
            r.setStoreLocationUid(e.getKey());
            r.setServiceUid(serviceUid);
            r.setQuantity(e.getValue());
            stockRepository.save(r);
        }
        log.info("{} split {} over the stores: {} of {} out of Main Store", LoggerUser.getEmail(), item.getServiceName(), sum, total);
        return split(serviceUid);
    }

    /** One line in the stores' log (nothing when nothing moved). */
    private void move(String storeUid, String itemUid, String kind, int quantity) {
        if (quantity == 0 || storeUid == null || itemUid == null)
            return;
        StoreLocationMove m = new StoreLocationMove();
        m.setStoreLocationUid(storeUid);
        m.setServiceUid(itemUid);
        m.setKind(kind);
        m.setQuantity(quantity);
        m.setMovedBy(cut(signedInName(), 120));
        moveRepository.save(m);
    }

    private String signedInName() {
        try {
            return nameOf(LoggerUser.getUser());
        } catch (RuntimeException none) {
            return null;
        }
    }

    private static String nameOf(com.midland.bar.Uaa.Model.User u) {
        if (u == null)
            return null;
        String n = ((u.getFirstName() == null ? "" : u.getFirstName()) + " " + (u.getLastName() == null ? "" : u.getLastName())).trim();
        return n.isEmpty() ? u.getUsername() : n;
    }

    // ---- Ripoti kwa store: given, sold, left (owner, 2026-12-07) ---------------

    /**
     * Every store other than Main Store (a keeper: only theirs) and, item by
     * item, what it had at the start of the period, was given (Gawa), gave
     * back, sold, was corrected by a count, and has at the end of it. Main
     * Store is the rest of the stock and is not in it.
     */
    @Transactional(readOnly = true)
    public Response<Map<String, Object>> report(String filter) {
        String b = branch();
        java.time.LocalDateTime[] range = com.midland.bar.Bar.Service.ReportRange.of(filter);
        List<StoreLocation> stores = new ArrayList<>();
        for (StoreLocation st : repository.findAllInBranch(b))
            if (!Boolean.TRUE.equals(st.getMainStore()))
                stores.add(st);
        // A keeper sees their own stores; whoever keeps none sees them all.
        Map<String, List<String>> keepersOf = new HashMap<>();
        Set<String> mine = new HashSet<>();
        String me = null;
        try {
            me = LoggerUser.getUser().getUid();
        } catch (RuntimeException none) {
            // not a user
        }
        Map<String, String> names = new HashMap<>();
        for (StoreKeeper k : keeperRepository.findAllInBranch(b)) {
            String n = names.computeIfAbsent(k.getUserUid(), u -> userRepository.findById(u).map(StoreLocationService::nameOf).orElse("-"));
            keepersOf.computeIfAbsent(k.getStoreLocationUid(), x -> new ArrayList<>()).add(n);
            if (k.getUserUid().equals(me))
                mine.add(k.getStoreLocationUid());
        }
        boolean keeper = stores.stream().anyMatch(st -> mine.contains(st.getUid()));
        if (keeper)
            stores.removeIf(st -> !mine.contains(st.getUid()));

        Map<String, BarServiceEntity> items = new HashMap<>();
        for (BarServiceEntity it : barServiceRepository.findActiveOfBranch(b))
            items.put(it.getUid(), it);
        // store -> item -> [now, given, back, sold, count, after the period]
        Map<String, Map<String, long[]>> t = new HashMap<>();
        for (StoreLocationStock r : stockRepository.findAllInBranch(b))
            t.computeIfAbsent(r.getStoreLocationUid(), x -> new HashMap<>())
                    .computeIfAbsent(r.getServiceUid(), x -> new long[6])[0] += r.getQuantity() == null ? 0 : r.getQuantity();
        for (StoreLocationMove m : moveRepository.findSince(b, range[0])) {
            long[] a = t.computeIfAbsent(m.getStoreLocationUid(), x -> new HashMap<>()).computeIfAbsent(m.getServiceUid(), x -> new long[6]);
            int q = m.getQuantity() == null ? 0 : m.getQuantity();
            if (!m.getMovedAt().isBefore(range[1])) {
                a[5] += q;
                continue;
            }
            switch (m.getKind()) {
                case StoreLocationMove.GIVEN -> a[1] += q;
                case StoreLocationMove.BACK -> a[2] -= q;
                case StoreLocationMove.SOLD -> a[3] -= q;
                default -> a[4] += q;
            }
        }
        List<Map<String, Object>> out = new ArrayList<>();
        for (StoreLocation st : stores) {
            List<Map<String, Object>> lines = new ArrayList<>();
            long given = 0, sold = 0, left = 0, soldValue = 0, leftValue = 0;
            for (var e : t.getOrDefault(st.getUid(), Map.of()).entrySet()) {
                BarServiceEntity it = items.get(e.getKey());
                if (it == null)
                    continue;
                long[] a = e.getValue();
                long end = a[0] - a[5];
                long start = end - a[1] + a[2] + a[3] - a[4];
                if (start == 0 && a[1] == 0 && a[2] == 0 && a[3] == 0 && a[4] == 0 && end == 0)
                    continue;
                long price = it.getPrice() == null ? 0 : it.getPrice();
                Map<String, Object> l = new LinkedHashMap<>();
                l.put("serviceUid", it.getUid());
                l.put("name", it.getServiceName());
                l.put("opening", start);
                l.put("given", a[1]);
                l.put("back", a[2]);
                l.put("sold", a[3]);
                l.put("counted", a[4]);
                l.put("left", end);
                l.put("soldValue", a[3] * price);
                l.put("unitsPerPack", it.getUnitsPerPack() == null || it.getUnitsPerPack() <= 0 ? 1 : it.getUnitsPerPack());
                l.put("packUnit", it.getPackUnit());
                lines.add(l);
                given += a[1];
                sold += a[3];
                left += end;
                soldValue += a[3] * price;
                leftValue += end * price;
            }
            lines.sort(Comparator.comparing((Map<String, Object> l) -> ((String) l.get("name")).toLowerCase()));
            Map<String, Object> s = new LinkedHashMap<>();
            s.put("uid", st.getUid());
            s.put("name", st.getName());
            s.put("place", st.getPlace());
            s.put("keepers", keepersOf.getOrDefault(st.getUid(), List.of()));
            s.put("given", given);
            s.put("sold", sold);
            s.put("left", left);
            s.put("soldValue", soldValue);
            s.put("leftValue", leftValue);
            s.put("lines", lines);
            out.add(s);
        }
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("from", range[0].toLocalDate().toString());
        res.put("to", range[1].minusDays(1).toLocalDate().toString());
        res.put("mine", keeper);
        res.put("stores", out);
        return new Response<>(res);
    }

    private BarServiceEntity item(String serviceUid) {
        if (serviceUid == null)
            return null;
        return barServiceRepository.findById(serviceUid)
                .filter(s -> branch().equals(s.getBranchUid()) && !Boolean.FALSE.equals(s.getIsActive()))
                .orElse(null);
    }

    private static String clean(String s) {
        if (s == null)
            return null;
        String t = s.trim().replaceAll("\\s+", " ");
        return t.isEmpty() ? null : t;
    }

    private static String cut(String s, int max) {
        return s == null || s.length() <= max ? s : s.substring(0, max);
    }
}
