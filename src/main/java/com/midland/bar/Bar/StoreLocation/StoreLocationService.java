package com.midland.bar.Bar.StoreLocation;

import com.midland.bar.Config.Security.LoggerUser;
import com.midland.bar.Utils.Responses.Response;
import com.midland.bar.Utils.Responses.ResponseList;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;

/** Setting > Zaidi > Store: the branch's stores, Main Store first and always there (owner, 2026-12-05). */
@Service
@RequiredArgsConstructor
@Slf4j
public class StoreLocationService {

    public static final String MAIN = "Main Store";
    private static final int MAX = 30;

    private final StoreLocationRepository repository;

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
        store.setKeeper(cut(clean(body.get("keeper")), 80));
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
        log.info("{} removed store {}", LoggerUser.getEmail(), store.getName());
        return new Response<>(true);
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
