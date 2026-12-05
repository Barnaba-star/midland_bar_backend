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
    }

    // ---- Gawa mzigo: an item's stock split over the stores --------------------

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
            if (q == null) {
                r.setIsActive(false);
            } else {
                r.setQuantity(q);
            }
            stockRepository.save(r);
        }
        for (Map.Entry<String, Integer> e : want.entrySet()) {
            StoreLocationStock r = new StoreLocationStock();
            r.setStoreLocationUid(e.getKey());
            r.setServiceUid(serviceUid);
            r.setQuantity(e.getValue());
            stockRepository.save(r);
        }
        log.info("{} split {} over the stores: {} of {} out of Main Store", LoggerUser.getEmail(), item.getServiceName(), sum, total);
        return split(serviceUid);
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
