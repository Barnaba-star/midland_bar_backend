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
    @Autowired com.midland.bar.Bar.StoreLocation.StoreHandoverService handoverService;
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

    @Test
    @SuppressWarnings("unchecked")
    void aKeeperSellsOnlyFromTheirStoreAndIsRefusedWhenItIsShort() {
        String branch = com.midland.bar.Config.Security.LoggerUser.getBranchUIDOrMain();
        User keeper = userRepository.findAll().stream()
                .filter(u -> u.getBranch() != null && branch.equals(u.getBranch().getUid()))
                .findFirst().orElse(null);
        org.junit.jupiter.api.Assumptions.assumeTrue(keeper != null, "needs a user in the local branch");
        var item = barServiceRepository.findAll().stream()
                .filter(x -> branch.equals(x.getBranchUid()) && !Boolean.FALSE.equals(x.getIsActive()))
                .findFirst().orElseThrow();
        item.setStockQuantity(48);
        barServiceRepository.save(item);
        StoreLocation counter = service.save(null, Map.of("name", "Stoo ya Counter")).getData();
        service.setSplit(item.getUid(), Map.of(counter.getUid(), 10));
        service.setKeeper(keeper.getUid(), List.of(counter.getUid()));

        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(keeper, null, List.of()));
        // Only Stoo ya Counter is theirs: 12 is more than its 10 - refused, nothing taken.
        assertThrows(com.midland.bar.Utils.Exceptions.BusinessException.class,
                () -> service.takeForSignedInUser(item.getUid(), item.getServiceName(), 12, 48));
        // 6 is fine: out of their store; Main Store keeps its 38.
        service.takeForSignedInUser(item.getUid(), item.getServiceName(), 6, 48);
        item.setStockQuantity(42);
        barServiceRepository.save(item);
        var rows = (List<Map<String, Object>>) service.split(item.getUid()).getData().get("stores");
        assertEquals(4, rows.stream().filter(r -> counter.getUid().equals(r.get("uid"))).findFirst().orElseThrow().get("quantity"));
        assertEquals(38, rows.stream().filter(r -> Boolean.TRUE.equals(r.get("mainStore"))).findFirst().orElseThrow().get("quantity"));

        // Ripoti kwa store: the keeper sees their counter - given 10, sold 6, 4 left.
        var report = service.report("TODAY").getData();
        assertEquals(Boolean.TRUE, report.get("mine"));
        var stores = (List<Map<String, Object>>) report.get("stores");
        assertEquals(1, stores.size(), "a keeper sees only their own store");
        var line = ((List<Map<String, Object>>) stores.get(0).get("lines")).stream()
                .filter(l -> item.getUid().equals(l.get("serviceUid"))).findFirst().orElseThrow();
        assertEquals(10L, line.get("given"));
        assertEquals(6L, line.get("sold"));
        assertEquals(4L, line.get("left"));
        assertEquals(0L, line.get("opening"));

        // Given Main Store too: 10 = their 4 first, then 6 from Main.
        String main = rows.stream().filter(r -> Boolean.TRUE.equals(r.get("mainStore"))).findFirst().orElseThrow().get("uid").toString();
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                userRepository.findByUsernameForAuthentication("root@root.com"), null, List.of()));
        service.setKeeper(keeper.getUid(), List.of(counter.getUid(), main));
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(keeper, null, List.of()));
        service.takeForSignedInUser(item.getUid(), item.getServiceName(), 10, 42);
        item.setStockQuantity(32);
        barServiceRepository.save(item);
        rows = (List<Map<String, Object>>) service.split(item.getUid()).getData().get("stores");
        assertEquals(0, rows.stream().filter(r -> counter.getUid().equals(r.get("uid"))).findFirst().orElseThrow().get("quantity"));
        assertEquals(32, rows.stream().filter(r -> Boolean.TRUE.equals(r.get("mainStore"))).findFirst().orElseThrow().get("quantity"));
        var mine = service.stockOfSignedInKeeper(List.of(item));
        assertEquals(32, mine.units().get(item.getUid()), "their report: Stoo ya Counter 0 + Main Store 32");
        assertTrue(mine.stores().contains("Stoo ya Counter"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void aKeeperCountsTheirStoreAndTheManagerReadsTheHandover() {
        String branch = com.midland.bar.Config.Security.LoggerUser.getBranchUIDOrMain();
        User keeper = userRepository.findAll().stream()
                .filter(u -> u.getBranch() != null && branch.equals(u.getBranch().getUid()))
                .findFirst().orElse(null);
        org.junit.jupiter.api.Assumptions.assumeTrue(keeper != null, "needs a user in the local branch");
        var item = barServiceRepository.findAll().stream()
                .filter(x -> branch.equals(x.getBranchUid()) && !Boolean.FALSE.equals(x.getIsActive()))
                .findFirst().orElseThrow();
        item.setStockQuantity(30);
        item.setTrackStock(true);
        barServiceRepository.save(item);
        StoreLocation counter = service.save(null, Map.of("name", "Stoo ya Hesabu")).getData();
        service.setSplit(item.getUid(), Map.of(counter.getUid(), 12));
        service.setKeeper(keeper.getUid(), List.of(counter.getUid()));

        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(keeper, null, List.of()));
        var lines = (List<Map<String, Object>>) handoverService.sheet().getData().get("lines");
        Map<String, Object> line = lines.stream().filter(l -> item.getUid().equals(l.get("serviceUid"))).findFirst().orElseThrow();
        assertEquals(12, line.get("expected"), "the system says 12 in their store");

        assertNull(handoverService.send(Map.of("counts", Map.of())).getData(), "nothing counted, nothing sent");
        var sent = handoverService.send(Map.of("counts", Map.of(item.getUid(), 10), "note", "2 zimevunjika")).getData();
        assertNotNull(sent);
        assertEquals(2, sent.getShortUnits());

        var list = handoverService.list("TODAY").getData();
        Map<String, Object> h = list.stream().filter(x -> sent.getUid().equals(x.get("uid"))).findFirst().orElseThrow();
        assertEquals("2 zimevunjika", h.get("note"));
        assertEquals(-2, ((List<Map<String, Object>>) h.get("lines")).get(0).get("diff"));

        // The manager confirms: the stock becomes what was counted - 30 -> 28, the keeper's store 12 -> 10.
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                userRepository.findByUsernameForAuthentication("root@root.com"), null, List.of()));
        var ok = handoverService.confirm(sent.getUid(), Map.of("note", "Sawa, zimeandikwa")).getData();
        assertNotNull(ok);
        assertEquals("CONFIRMED", ok.getStatus());
        assertEquals(28, barServiceRepository.findById(item.getUid()).orElseThrow().getStockQuantity());
        var rows = (List<Map<String, Object>>) service.split(item.getUid()).getData().get("stores");
        assertEquals(10, rows.stream().filter(r -> counter.getUid().equals(r.get("uid"))).findFirst().orElseThrow().get("quantity"));
        assertNull(handoverService.confirm(sent.getUid(), Map.of()).getData(), "confirmed once only");
    }
}
