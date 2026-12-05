package com.midland.bar.Bar;

import com.midland.bar.Bar.StoreLocation.StoreLocation;
import com.midland.bar.Bar.StoreLocation.StoreLocationService;
import com.midland.bar.Uaa.Model.User;
import com.midland.bar.Uaa.Repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Setting > Store: Main Store is there by itself and stays; others are added, named once, and removed. */
@SpringBootTest
@org.junit.jupiter.api.Tag("local")
@Transactional
class StoreLocationTest {

    @Autowired UserRepository userRepository;
    @Autowired StoreLocationService service;
    @Autowired com.midland.bar.Bar.Repository.BarServiceRepository barServiceRepository;

    @BeforeEach
    void signIn() {
        User user = userRepository.findByUsernameForAuthentication("root@root.com");
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(user, null, List.of()));
    }

    @Test
    void mainStoreByDefaultOthersAddedAndRemoved() {
        List<StoreLocation> first = service.list().getData();
        StoreLocation main = first.get(0);
        assertEquals(StoreLocationService.MAIN, main.getName());
        assertTrue(main.getMainStore());
        assertEquals(first.size(), service.list().getData().size(), "Main Store is made once, not every time");

        StoreLocation bar = service.save(null, Map.of("name", "Stoo ya  Bar", "place", "Nyuma ya kaunta")).getData();
        assertNotNull(bar);
        assertEquals("Stoo ya Bar", bar.getName());
        assertNull(service.save(null, Map.of("name", "stoo ya bar")).getData(), "same name twice is refused");

        assertNull(service.remove(main.getUid()).getData(), "Main Store cannot be deleted");
        assertEquals(Boolean.TRUE, service.remove(bar.getUid()).getData());
        assertTrue(service.list().getData().stream().noneMatch(s -> s.getUid().equals(bar.getUid())));
    }

    @Test
    @SuppressWarnings("unchecked")
    void gawaSplitsAnItemAndTheRestStaysInMainStore() {
        String branch = com.midland.bar.Config.Security.LoggerUser.getBranchUIDOrMain();
        var item = barServiceRepository.findAll().stream()
                .filter(s -> branch.equals(s.getBranchUid()) && !Boolean.FALSE.equals(s.getIsActive()))
                .findFirst().orElseThrow();
        item.setStockQuantity(20);
        barServiceRepository.save(item);
        StoreLocation a = service.save(null, Map.of("name", "Store A")).getData();
        StoreLocation b = service.save(null, Map.of("name", "Store B")).getData();

        var before = (List<Map<String, Object>>) service.split(item.getUid()).getData().get("stores");
        assertEquals(20, before.get(0).get("quantity"), "all of it in Main Store at first");

        assertNull(service.setSplit(item.getUid(), Map.of(a.getUid(), 15, b.getUid(), 6)).getData(), "more than there is is refused");
        var after = service.setSplit(item.getUid(), Map.of(a.getUid(), 5, b.getUid(), 3)).getData();
        var rows = (List<Map<String, Object>>) after.get("stores");
        Map<String, Object> main = rows.stream().filter(r -> Boolean.TRUE.equals(r.get("mainStore"))).findFirst().orElseThrow();
        assertEquals(12, main.get("quantity"), "20 - 5 - 3 stays in Main Store");
        assertEquals(5, rows.stream().filter(r -> a.getUid().equals(r.get("uid"))).findFirst().orElseThrow().get("quantity"));

        service.remove(a.getUid());
        var gone = (List<Map<String, Object>>) service.split(item.getUid()).getData().get("stores");
        assertEquals(17, gone.stream().filter(r -> Boolean.TRUE.equals(r.get("mainStore"))).findFirst().orElseThrow().get("quantity"),
                "a removed store's share goes back to Main Store");
    }

    @Test
    void aUserIsGivenStoresAndLosesThemWhenAStoreGoes() {
        String branch = com.midland.bar.Config.Security.LoggerUser.getBranchUIDOrMain();
        User user = userRepository.findAll().stream()
                .filter(u -> u.getBranch() != null && branch.equals(u.getBranch().getUid()))
                .findFirst().orElse(null);
        org.junit.jupiter.api.Assumptions.assumeTrue(user != null, "needs a user in the local branch");
        String main = service.list().getData().get(0).getUid();
        StoreLocation a = service.save(null, Map.of("name", "Store Keepers A")).getData();

        var held = service.setKeeper(user.getUid(), List.of(main, a.getUid())).getData();
        assertEquals(2, held.size());
        assertEquals(2, service.keepers().getData().get(user.getUid()).size());
        assertNull(service.setKeeper(user.getUid(), List.of("no-such-store")).getData(), "an unknown store is refused");

        service.remove(a.getUid());
        assertEquals(1, service.keepers().getData().get(user.getUid()).size(), "a removed store leaves its keepers");
        assertEquals(0, service.setKeeper(user.getUid(), List.of()).getData().size(), "an empty list takes them all away");
    }
}
