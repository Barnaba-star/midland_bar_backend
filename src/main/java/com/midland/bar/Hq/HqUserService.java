package com.midland.bar.Hq;

import com.midland.bar.Setting.Model.Branch;
import com.midland.bar.Setting.Model.Role;
import com.midland.bar.Setting.Repository.BranchRepository;
import com.midland.bar.Uaa.Model.User;
import com.midland.bar.Uaa.Repository.UserRepository;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Accounts MidlandHQ registers once for every system. HQ sends the bcrypt
 * hash, never the password, and the same hash works here because every
 * Midland system stores passwords with BCrypt.
 * A ROOT account is never touched from HQ.
 */
@Service
@RequiredArgsConstructor
public class HqUserService {

    /** Roles HQ may never hand out here. */
    private static final Set<String> NEVER = Set.of("ROOT");

    private final UserRepository userRepository;
    private final BranchRepository branchRepository;
    private final EntityManager em;

    @Transactional(readOnly = true)
    public List<Map<String, Object>> branches() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Branch b : em.createQuery("SELECT b FROM Branch b WHERE b.isActive = true ORDER BY b.branchName", Branch.class)
                .getResultList()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("uid", b.getUid());
            m.put("code", b.getBranchCode());
            m.put("name", b.getBranchName());
            m.put("status", b.getStatus());
            m.put("mainOffice", "ROOT".equalsIgnoreCase(b.getBranchCode()));
            out.add(m);
        }
        return out;
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> roles() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Role r : em.createQuery("SELECT r FROM Role r ORDER BY r.name", Role.class).getResultList()) {
            if (r.getName() == null || NEVER.contains(r.getName().toUpperCase()))
                continue;
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("name", r.getName());
            m.put("category", r.getCategory());
            m.put("description", r.getDescription());
            out.add(m);
        }
        return out;
    }

    /** Every account except ROOT - HQ finds people with the same username in several systems. */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> users() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (User u : em.createQuery("SELECT u FROM User u WHERE u.isActive = true ORDER BY u.username", User.class)
                .getResultList()) {
            if (Boolean.TRUE.equals(u.getIsRoot()))
                continue;
            out.add(view(u));
        }
        return out;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> user(String username) {
        User u = userRepository.findByUsername(username);
        if (u == null || Boolean.TRUE.equals(u.getIsRoot())) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("exists", false);
            m.put("username", username);
            return m;
        }
        return view(u);
    }

    /**
     * Create the account, or update one HQ already manages. An account that
     * exists here but is not HQ's is only taken over when HQ says link=true
     * (the owner pressed "Unganisha").
     */
    @Transactional
    public Map<String, Object> upsert(HqUserDTO d) {
        String username = d.username() == null ? "" : d.username().trim();
        if (username.length() < 3)
            throw bad("USERNAME_REQUIRED");
        checkHash(d.passwordHash());

        User u = userRepository.findByUsername(username);
        if (u != null && Boolean.TRUE.equals(u.getIsRoot()))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "ROOT_ACCOUNT");
        if (u != null && !Boolean.TRUE.equals(u.getHqLinked()) && !Boolean.TRUE.equals(d.link()))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "USERNAME_TAKEN");
        if (u == null && userRepository.countUsername(username) > 0)
            throw new ResponseStatusException(HttpStatus.CONFLICT, "USERNAME_TAKEN");

        Branch home = branch(d.branchCode());
        List<Role> roles = roles(d.roles());

        boolean created = u == null;
        if (created) {
            u = new User();
            u.setUsername(username);
        }
        u.setHqLinked(true);
        if (d.firstName() != null) u.setFirstName(d.firstName());
        if (d.middleName() != null) u.setMiddleName(d.middleName());
        if (d.lastName() != null) u.setLastName(d.lastName());
        if (d.phone() != null) u.setPhone(d.phone());
        if (d.email() != null) u.setEmail(d.email());
        u.setBranch(home);
        u.setRoles(new ArrayList<>(roles));
        Set<Branch> extra = new HashSet<>();
        if (d.extraBranchCodes() != null)
            for (String code : d.extraBranchCodes())
                if (code != null && !code.equalsIgnoreCase(home.getBranchCode()))
                    extra.add(branch(code));
        u.setExtraBranches(extra);
        u.setIsBlocked(Boolean.TRUE.equals(d.blocked()));
        applyPassword(u, d.passwordHash(), d.mustChangePassword());
        userRepository.save(u);

        Map<String, Object> out = view(u);
        out.put("created", created);
        return out;
    }

    /** A password changed elsewhere (in HQ or another system) - the same hash here. */
    @Transactional
    public Map<String, Object> password(String username, String hash, Boolean mustChange) {
        checkHash(hash);
        User u = linked(username);
        applyPassword(u, hash, mustChange);
        userRepository.save(u);
        return view(u);
    }

    @Transactional
    public Map<String, Object> block(String username, boolean blocked) {
        User u = linked(username);
        u.setIsBlocked(blocked);
        userRepository.save(u);
        return view(u);
    }

    /** HQ accounts whose password changed here since a moment - HQ carries the change to the others. */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> changes(LocalDateTime since) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (User u : em.createQuery("""
                SELECT u FROM User u WHERE u.hqLinked = true AND u.passwordChangedAt > :since ORDER BY u.passwordChangedAt
                """, User.class).setParameter("since", since).getResultList()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("username", u.getUsername());
            m.put("passwordHash", u.getPassword());
            m.put("mustChangePassword", Boolean.TRUE.equals(u.getMustChangePassword()));
            m.put("changedAt", u.getPasswordChangedAt().toString());
            out.add(m);
        }
        return out;
    }

    private void applyPassword(User u, String hash, Boolean mustChange) {
        u.setPassword(hash);
        boolean must = Boolean.TRUE.equals(mustChange);
        u.setMustChangePassword(must);
        u.setActivationAttempts(0);
        // A first password from HQ waits a week to be replaced; after that HQ sends a new one.
        u.setActivationExpiresAt(must ? LocalDateTime.now().plusDays(7) : null);
    }

    private User linked(String username) {
        User u = userRepository.findByUsername(username);
        if (u == null || Boolean.TRUE.equals(u.getIsRoot()) || !Boolean.TRUE.equals(u.getHqLinked()))
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "NOT_HQ_ACCOUNT");
        return u;
    }

    private Branch branch(String code) {
        Branch b = code == null ? null : branchRepository.findByBranchCode(code.trim());
        if (b == null || Boolean.FALSE.equals(b.getIsActive()))
            throw bad("BRANCH_NOT_FOUND:" + code);
        return b;
    }

    private List<Role> roles(List<String> names) {
        if (names == null || names.isEmpty())
            throw bad("ROLE_REQUIRED");
        List<Role> out = new ArrayList<>();
        for (String n : names) {
            if (n == null || NEVER.contains(n.trim().toUpperCase()))
                throw bad("ROLE_NOT_ALLOWED:" + n);
            List<Role> found = em.createQuery("SELECT r FROM Role r WHERE UPPER(r.name) = :n", Role.class)
                    .setParameter("n", n.trim().toUpperCase()).getResultList();
            if (found.isEmpty())
                throw bad("ROLE_NOT_FOUND:" + n);
            out.add(found.get(0));
        }
        return out;
    }

    private static void checkHash(String hash) {
        if (hash == null || !hash.matches("^\\$2[aby]?\\$\\d{2}\\$[./A-Za-z0-9]{53}$"))
            throw bad("BAD_PASSWORD_HASH");
    }

    private static ResponseStatusException bad(String why) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, why);
    }

    private static Map<String, Object> view(User u) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("exists", true);
        m.put("username", u.getUsername());
        m.put("hqLinked", Boolean.TRUE.equals(u.getHqLinked()));
        m.put("firstName", u.getFirstName());
        m.put("middleName", u.getMiddleName());
        m.put("lastName", u.getLastName());
        m.put("phone", u.getPhone());
        m.put("email", u.getEmail());
        m.put("branchCode", u.getHomeBranch() == null ? null : u.getHomeBranch().getBranchCode());
        m.put("branchName", u.getHomeBranch() == null ? null : u.getHomeBranch().getBranchName());
        List<String> extra = new ArrayList<>();
        if (u.getExtraBranches() != null)
            u.getExtraBranches().forEach(b -> extra.add(b.getBranchCode()));
        m.put("extraBranchCodes", extra);
        List<String> roles = new ArrayList<>();
        if (u.getRoles() != null)
            u.getRoles().forEach(r -> roles.add(r.getName()));
        m.put("roles", roles);
        m.put("blocked", Boolean.TRUE.equals(u.getIsBlocked()));
        m.put("mustChangePassword", Boolean.TRUE.equals(u.getMustChangePassword()));
        m.put("lastSeen", u.getLastSeen() == null ? null : u.getLastSeen().toString());
        return m;
    }

    public record HqUserDTO(String username, String passwordHash, Boolean mustChangePassword,
                            String firstName, String middleName, String lastName, String phone, String email,
                            String branchCode, List<String> roles, List<String> extraBranchCodes,
                            Boolean blocked, Boolean link) {
    }
}
