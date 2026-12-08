package com.midland.bar.Bar.Service;

import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** An order for a chosen store reaches that store's keepers only (owner, 2026-12-07). */
class StaffOrderStoreVisibilityTest {

    @Test
    void noStoreChosenIsSeenByEveryStation() {
        assertTrue(StaffOrderService.seesStore(null, true, Set.of(), Set.of("vip")));
    }

    @Test
    void keeperOfTheStoreSeesIt() {
        assertTrue(StaffOrderService.seesStore("vip", true, Set.of("vip"), Set.of("vip", "main")));
    }

    @Test
    void otherCounterDoesNotSeeIt() {
        assertFalse(StaffOrderService.seesStore("vip", true, Set.of("main"), Set.of("vip", "main")));
        assertFalse(StaffOrderService.seesStore("vip", true, Set.of(), Set.of("vip")));
    }

    @Test
    void storeWithNoKeeperIsSeenByEveryStation() {
        assertFalse(StaffOrderService.seesStore("vip", true, Set.of("main"), Set.of("main"))); // a keeper sees their own stores only (owner, 2026-12-08)
        assertTrue(StaffOrderService.seesStore("vip", true, Set.of(), Set.of("main")));
    }

    @Test
    void managerSeesEveryOrder() {
        assertTrue(StaffOrderService.seesStore("vip", false, Set.of(), Set.of("vip")));
    }
}
