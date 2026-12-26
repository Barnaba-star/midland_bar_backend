package com.midland.bar.Config.Security;

import com.midland.bar.Bar.Model.SalesOpened;
import com.midland.bar.Utils.Exceptions.BusinessException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;
import java.util.regex.Pattern;

/**
 * A staff member signed in with their code and PIN (not a user account).
 *
 * Such a session is boxed in three ways:
 *  - the filter lets it reach only the Staff Sell paths below (403 elsewhere);
 *  - its token carries only VIEW_SALES / SAVE_SALES / VIEW_SERVICE;
 *  - the services check every code and bill it touches is the staff member's own.
 */
public final class StaffSession {

    private StaffSession() {}

    /** Put on the Authentication as its details. */
    public record Info(String staffUid, String staffCode) {}

    private record Route(String method, Pattern path) {}

    private static final List<Route> ALLOWED = List.of(
            new Route("GET", Pattern.compile("^/bar/staffSell/[^/]+$")),
            new Route("GET", Pattern.compile("^/bar/live$")),
            new Route("POST", Pattern.compile("^/bar/staffSell/openBill$")),
            // Bodaboda code on a bill (owner, 2026-12-07).
            new Route("GET", Pattern.compile("^/bar/bodaboda/code/[^/]+$")),
            new Route("POST", Pattern.compile("^/bar/bodaboda/register$")),
            new Route("POST", Pattern.compile("^/bar/bodaboda/bill/[^/]+$")),
            // Naanza zamu / Namaliza zamu (owner, 2026-12-05).
            new Route("POST", Pattern.compile("^/bar/staffSell/[^/]+/duty$")),
            // Ondoka: their empty bills go with them (owner, 2026-12-26).
            new Route("POST", Pattern.compile("^/bar/staffSell/[^/]+/leave$")),
            new Route("POST", Pattern.compile("^/bar/staffSell/[^/]+/social$")),
            // Handing a bill to a colleague going on with the customer.
            new Route("GET", Pattern.compile("^/bar/staffSell/colleagues$")),
            new Route("POST", Pattern.compile("^/bar/staffSell/transfer$")),
            // Their own progress on Jack Point, the waiters' game.
            new Route("POST", Pattern.compile("^/bar/jackPoints/mine$")),
            new Route("GET", Pattern.compile("^/bar/staffSell/handover/[^/]+$")),
            new Route("POST", Pattern.compile("^/bar/staffSell/handover/[^/]+/send$")),
            new Route("POST", Pattern.compile("^/bar/staffSell/handover/[^/]+/recall$")),
            new Route("POST", Pattern.compile("^/bar/staffOrders/addItem$")),
            new Route("POST", Pattern.compile("^/bar/staffOrders/[^/]+/removeLine/[^/]+$")),
            new Route("POST", Pattern.compile("^/bar/staffOrders/send/[^/]+$")),
            new Route("POST", Pattern.compile("^/bar/staffOrders/exchange$")),
            new Route("POST", Pattern.compile("^/bar/staffOrders/offline$")),
            new Route("GET", Pattern.compile("^/bar/findBarSalesList/[^/]+$")),
            new Route("POST", Pattern.compile("^/bar/deleteEmptyBill/[^/]+$")),
            new Route("GET", Pattern.compile("^/bar/findBarServiceList$")),
            new Route("GET", Pattern.compile("^/bar/shift/current$")),
            // Printing a bill: the receipt (own bills only - see BillPaymentService.receipt) and the branch logo on it.
            new Route("GET", Pattern.compile("^/bar/findBillReceipt/[^/]+$")),
            new Route("GET", Pattern.compile("^/systemSetting/logo$")),
            // "Paid by phone, from this name" on their own bill.
            new Route("POST", Pattern.compile("^/bar/bills/[^/]+/paymentNote$")),
            // Ofa / deni customers for that note (names only).
            new Route("GET", Pattern.compile("^/bar/bills/noteCustomers$")),
            // Customer loyalty: the rule, and the customer naming themselves on a bill.
            new Route("GET", Pattern.compile("^/bar/loyalty/rule$")),
            new Route("GET", Pattern.compile("^/bar/loyalty/bills/[^/]+/ask$")),
            new Route("POST", Pattern.compile("^/bar/loyalty/(identify|register)$")),
            new Route("POST", Pattern.compile("^/bar/loyalty/bills/[^/]+$")),
            // Their own PIN, a manager approving.
            new Route("POST", Pattern.compile("^/bar/staffSell/resetPin$")),
            // Tables calling / ordering from the customers' window (owner, 2026-11-09):
            // the waiter sees them, goes, and takes a table's order onto their own bill.
            new Route("GET", Pattern.compile("^/bar/tables/(calls|orders)$")),
            new Route("POST", Pattern.compile("^/bar/tables/calls/[^/]+/done$")),
            new Route("POST", Pattern.compile("^/bar/tables/orders/[^/]+/(accept|reject)$")),
            // Their bill's own QR, to show the customer (owner, 2026-11-10).
            new Route("GET", Pattern.compile("^/bar/tables/billQr/[^/]+$")),
            // Their own picture (owner, 2026-11-12).
            new Route("POST", Pattern.compile("^/bar/staffSell/photo(/remove)?$")),
            // Their phone's push alarm (owner, 2026-11-15).
            new Route("POST", Pattern.compile("^/bar/push/(register|unregister)$")),
            // Areas with their own prices (owner, 2026-12-03): pick one, move their own bill.
            new Route("GET", Pattern.compile("^/bar/areas(/prices)?$")),
            new Route("POST", Pattern.compile("^/bar/bills/[^/]+/area$")),
            new Route("GET", Pattern.compile("^/uploads/.+$"))
    );

    /** Whether a staff session may make this request at all. */
    public static boolean allows(String method, String path) {
        if (path == null)
            return false;
        if ("OPTIONS".equalsIgnoreCase(method) || path.startsWith("/authentication/") || path.equals("/error"))
            return true;
        return ALLOWED.stream().anyMatch(r -> r.method().equalsIgnoreCase(method) && r.path().matcher(path).matches());
    }

    private static Info info() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null && auth.getDetails() instanceof Info i ? i : null;
    }

    /** The signed-in staff member's uid, or null for an ordinary login. */
    public static String staffUid() {
        Info i = info();
        return i == null ? null : i.staffUid();
    }

    /** True while the request comes from a staff code sign-in. */
    public static boolean active() {
        return info() != null;
    }

    /** A staff session may only use its own code. No-op for ordinary logins. */
    public static void requireOwnCode(String code) {
        Info i = info();
        if (i == null)
            return;
        if (code == null || !sameCode(code, i.staffCode()))
            throw new BusinessException("You can only work with your own bills");
    }

    /** A staff session may only touch its own bills. No-op for ordinary logins. */
    public static void requireOwnBill(SalesOpened bill) {
        requireOwnStaff(bill == null ? null : bill.getStaffUid());
    }

    public static void requireOwnStaff(String staffUid) {
        Info i = info();
        if (i == null)
            return;
        if (staffUid == null || !staffUid.equals(i.staffUid()))
            throw new BusinessException("You can only work with your own bills");
    }

    /** "7" and "007" are the same code (the keypad's leading zeros). */
    private static boolean sameCode(String a, String b) {
        String x = a.trim().toUpperCase(), y = b.trim().toUpperCase();
        if (x.equals(y))
            return true;
        try {
            return x.matches("\\d+") && y.matches("\\d+") && Integer.parseInt(x) == Integer.parseInt(y);
        } catch (NumberFormatException e) {
            return false;
        }
    }
}
