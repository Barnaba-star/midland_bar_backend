package com.midland.bar.Config.Security;

import com.midland.bar.Setting.Model.Role;
import com.midland.bar.Uaa.Model.User;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MainOfficeRolesTest {

    private static Role role(String code) {
        Role r = new Role();
        r.setCode(code);
        return r;
    }

    private static User user(String... codes) {
        User u = new User();
        u.setRoles(Arrays.stream(codes).map(MainOfficeRolesTest::role).toList());
        return u;
    }

    @Test
    void adminSeesOnlyItsOwnBranchesAndOnlyTheRolesBelowItsOwn() {
        User admin = user("ADMIN");
        // Owner, 2026-11-13: only ROOT and DIRECTOR see every branch.
        assertFalse(MainOfficeRoles.seesAllBranches(admin));
        assertTrue(MainOfficeRoles.seesAllBranches(user("DIRECTOR")));
        assertFalse(MainOfficeRoles.seesAllRoles(admin));
        List<String> codes = MainOfficeRoles.visibleRoleCodes(admin);
        assertTrue(codes.contains("CEO") && codes.contains("STAFF"));
        assertFalse(codes.contains("ADMIN") || codes.contains("DIRECTOR") || codes.contains("ROOT"));
        assertFalse(MainOfficeRoles.canSee(admin, role("DIRECTOR")));
    }

    @Test
    void adminCannotTouchSomeoneHoldingABigRole() {
        User admin = user("ADMIN");
        assertTrue(MainOfficeRoles.outOfReach(admin, user("DIRECTOR")));
        assertTrue(MainOfficeRoles.outOfReach(admin, user("ADMIN")));
        User root = user();
        root.setIsRoot(true);
        assertTrue(MainOfficeRoles.outOfReach(admin, root));
        assertFalse(MainOfficeRoles.outOfReach(admin, user("CASHIER")));
        assertFalse(MainOfficeRoles.outOfReach(admin, user("STAFF")));
    }

    @Test
    void directorAndStaffAreAsBefore() {
        assertNull(MainOfficeRoles.visibleRoleCodes(user("DIRECTOR")));
        assertFalse(MainOfficeRoles.outOfReach(user("DIRECTOR"), user("ADMIN")));
        assertFalse(MainOfficeRoles.seesAllBranches(user("STAFF")));
        assertFalse(MainOfficeRoles.visibleRoleCodes(user("STAFF")).contains("STAFF"));
    }

    @Test
    void directorPicksUpTheCeosPosPermissionsButNothingRootOnly() {
        assertTrue(MainOfficeRoles.getsCeoPos(user("DIRECTOR")));
        assertFalse(MainOfficeRoles.getsCeoPos(user("STAFF")));
        assertFalse(MainOfficeRoles.getsCeoPos(user("ADMIN")));
        assertFalse(MainOfficeRoles.getsCeoPos(user("CEO")));
        List<String> got = MainOfficeRoles.ceoPosPermissions(
                List.of("SAVE_SALES", "DELETE_SALES", "PAY_STAFF", "REFUND_SALES", "ROOT", "SAVE_PLATFORM_SETTING", "PAY_COMMISSION"));
        assertTrue(got.containsAll(List.of("SAVE_SALES", "DELETE_SALES", "PAY_STAFF", "REFUND_SALES")));
        assertFalse(got.contains("ROOT") || got.contains("SAVE_PLATFORM_SETTING") || got.contains("PAY_COMMISSION"));
        assertTrue(MainOfficeRoles.ceoPosPermissions(null).isEmpty());
    }
}
