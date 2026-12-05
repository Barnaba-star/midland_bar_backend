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
        log.info("{} removed store {}", LoggerUser.getEmail(), store.getName());
        return new Response<>(true);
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
