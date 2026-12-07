package com.midland.bar.Bar.Approval;

import com.midland.bar.Config.Security.LoggerUser;
import com.midland.bar.Setting.Model.Role;
import com.midland.bar.Uaa.Model.User;

import java.util.Set;
import java.util.function.Supplier;

/**
 * Who may pay out of Mapato & Matumizi / Manunuzi straight away (owner,
 * 2026-12-07): the CEO and the main office. A cashier, accountant or manager
 * asks, and the money goes out only when the CEO approves - then the payout
 * is recorded as theirs (they hand the cash over, it is in their cash-up).
 */
public final class SpendApproval {

    public static final Set<String> APPROVERS = Set.of("CEO", "ROOT", "DIRECTOR", "ADMIN");

    /** The request being carried out by the CEO's approval. */
    public record Approved(String requesterEmail, String requesterName, String approverName) {}

    private static final ThreadLocal<Approved> CURRENT = new ThreadLocal<>();

    private SpendApproval() {}

    public static Approved current() {
        return CURRENT.get();
    }

    static <T> T run(Approved a, Supplier<T> job) {
        CURRENT.set(a);
        try {
            return job.get();
        } finally {
            CURRENT.remove();
        }
    }

    public static boolean isApprover() {
        try {
            User u = LoggerUser.getUser();
            if (u == null)
                return false;
            if (Boolean.TRUE.equals(u.getIsRoot()))
                return true;
            return u.getRoles() != null && u.getRoles().stream().map(Role::getCode).anyMatch(APPROVERS::contains);
        } catch (RuntimeException none) {
            return false;
        }
    }

    /** Pays now: an approver, or a request the CEO has just approved. */
    public static boolean mayPayDirectly() {
        return CURRENT.get() != null || isApprover();
    }

    public static String nameOf(User u) {
        if (u == null)
            return null;
        String n = ((u.getFirstName() == null ? "" : u.getFirstName()) + " " + (u.getLastName() == null ? "" : u.getLastName())).trim();
        return n.isEmpty() ? u.getUsername() : n;
    }
}
