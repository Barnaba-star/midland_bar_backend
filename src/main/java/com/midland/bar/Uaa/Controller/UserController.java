package com.midland.bar.Uaa.Controller;
import com.midland.bar.Config.Security.JwtTokenUtil;
import com.midland.bar.Setting.Model.Branch;
import com.midland.bar.Uaa.Dto.DataDTO;
import com.midland.bar.Uaa.Dto.LoginDTO;
import com.midland.bar.Uaa.Model.User;
import com.midland.bar.Uaa.Support.ActivationCode;
import jakarta.validation.Valid;
import com.midland.bar.Setting.Dto.ExpiredSubscriptionPaymentDTO;
import com.midland.bar.Setting.Service.SettingService;
import com.midland.bar.Setting.Service.PlatformSettingService;
import com.midland.bar.Uaa.Repository.UserRepository;
import com.midland.bar.Uaa.Service.UserService;
import com.midland.bar.Utils.Responses.Response;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.List;

@RestController
@RequestMapping("/authentication")
@RequiredArgsConstructor
public class UserController {
    @Autowired
    private  UserService userService;
    private final com.midland.bar.Config.Security.BranchAccess branchAccess;
    private final UserRepository userRepository;
    private final com.midland.bar.Setting.Mfumo.MfumoService mfumoService;
    private final PasswordEncoder passwordEncoder;
    private final JwtTokenUtil jwtTokenUtil;
    private final PlatformSettingService platformSettingService;
    private final SettingService settingService;
    private final com.midland.bar.Config.Security.LoginThrottle loginThrottle;
    private final com.midland.bar.Uaa.Service.PasswordResetService passwordResetService;




    /**
     * "Umesahau password?": a new password for an account, approved on the
     * spot by a senior login (see PasswordResetService for who may approve).
     */
    @PostMapping("/forgotPassword")
    public ResponseEntity<Map<String, Object>> forgotPassword(@RequestBody com.midland.bar.Uaa.Dto.ForgotPasswordDTO dto,
                                                              jakarta.servlet.http.HttpServletRequest request) {
        String problem = passwordResetService.reset(dto, request);
        Map<String, Object> body = new LinkedHashMap<>();
        if (problem == null) {
            body.put("status", 200);
            body.put("code", "PASSWORD_RESET");
            return ResponseEntity.ok(body);
        }
        if (problem.startsWith("LOCKED:")) {
            body.put("status", 429);
            body.put("code", "TOO_MANY_ATTEMPTS");
            body.put("minutes", Long.parseLong(problem.substring(7)));
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS).body(body);
        }
        body.put("status", 400);
        body.put("code", problem);
        return ResponseEntity.badRequest().body(body);
    }

    @PostMapping("/login")
    public ResponseEntity<?> login(@RequestBody LoginDTO loginDTO, HttpServletResponse response,
                                   jakarta.servlet.http.HttpServletRequest request) {
        if (loginDTO == null) {
            return ResponseEntity
                    .badRequest()
                    .body("Provide Login Details");
        }
        // A browser's autofill or a phone keyboard leaves a space at the end
        // ("root@root.com "); the app trimmed it, the website did not, so
        // the same login worked in one and failed in the other.
        if (loginDTO.getUsername() != null)
            loginDTO.setUsername(loginDTO.getUsername().trim());

        // Too many wrong guesses lately: closed for a while, right or wrong.
        long locked = loginThrottle.lockedMinutes(loginDTO.getUsername(), request);
        if (locked > 0) {
            return tooManyAttempts(locked);
        }

        // An unknown username gets the same answer as a wrong password, so
        // the reply never tells a guesser which usernames exist.
        User user = userRepository.findByUsername(loginDTO.getUsername());
        if (user == null) {
            long lockedNow = loginThrottle.failed(loginDTO.getUsername(), request);
            if (lockedNow > 0) {
                return tooManyAttempts(lockedNow);
            }
            return ResponseEntity
                    .status(HttpStatus.UNAUTHORIZED)
                    .body("Invalid Username or Password");
        }

        boolean awaitingActivation = Boolean.TRUE.equals(user.getMustChangePassword());

        if (!passwordEncoder.matches(loginDTO.getPassword(), user.getPassword())) {
            // A six-digit code is a million guesses, which is nothing to a
            // machine. Spend them and the code dies - an admin re-sends a new
            // one. A real password has no such counter; wearing one out by
            // guessing would be a way to lock people out of their own accounts.
            if (awaitingActivation) {
                int attempts = user.getActivationAttempts() == null ? 0 : user.getActivationAttempts();
                user.setActivationAttempts(attempts + 1);
                if (attempts + 1 >= ActivationCode.MAX_ATTEMPTS) {
                    user.setActivationExpiresAt(LocalDateTime.now());
                }
                userRepository.save(user);
            }
            long lockedNow = loginThrottle.failed(loginDTO.getUsername(), request);
            if (lockedNow > 0) {
                return tooManyAttempts(lockedNow);
            }
            return ResponseEntity
                    .status(HttpStatus.UNAUTHORIZED)
                    .body("Invalid Username or Password");
        }
        loginThrottle.succeeded(loginDTO.getUsername());

        if (Boolean.TRUE.equals(user.getIsBlocked())) {
            // A code, not a sentence: "Account Blocked" reached the screen in
            // English and read like a fault rather than a decision somebody
            // made about this person.
            Map<String, Object> blocked = new LinkedHashMap<>();
            blocked.put("status", 403);
            blocked.put("code", "ACCOUNT_BLOCKED");
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(blocked);
        }

        // The right code, but too late - or already spent on wrong guesses.
        // Says so plainly, because "wrong password" would send them hunting
        // for a typo in something that was never going to work again.
        if (awaitingActivation
                && user.getActivationExpiresAt() != null
                && user.getActivationExpiresAt().isBefore(LocalDateTime.now())) {
            Map<String, Object> expiredCode = new LinkedHashMap<>();
            expiredCode.put("status", 403);
            expiredCode.put("code", "ACTIVATION_CODE_EXPIRED");
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(expiredCode);
        }

        // An account with no roles used to be handed ROOT by the token
        // builder. It no longer is, which leaves it with nothing at all -
        // so say that, rather than letting them in to an empty application.
        boolean hasRole = user.getRoles() != null && !user.getRoles().isEmpty();
        if (!hasRole && !Boolean.TRUE.equals(user.getIsRoot())) {
            Map<String, Object> noRole = new LinkedHashMap<>();
            noRole.put("status", 403);
            noRole.put("code", "NO_ROLE_ASSIGNED");
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(noRole);
        }

        // Several branches: they choose one to work in, and this session is that
        // branch. ROOT and DIRECTOR may use any branch, STAFF the ones they
        // registered - MIDLAND, their home, first and the default (BranchAccess).
        List<Branch> workBranches = branchAccess.allowed(user);
        if (workBranches.size() > 1) {
            String chosen = loginDTO.getBranchUID();
            if (chosen == null || chosen.isBlank()) {
                List<Map<String, Object>> choices = new java.util.ArrayList<>();
                for (Branch b : workBranches) {
                    Map<String, Object> c = new LinkedHashMap<>();
                    c.put("uid", b.getUid());
                    c.put("branchName", b.getBranchName());
                    c.put("branchCode", b.getBranchCode());
                    boolean home = user.getHomeBranch() != null && b.getUid().equals(user.getHomeBranch().getUid());
                    c.put("home", home);
                    // STAFF in a customer's branch: look, don't touch.
                    c.put("viewOnly", !home && !branchAccess.seesEveryBranch(user) && branchAccess.isMainOffice(user));
                    choices.add(c);
                }
                Map<String, Object> choose = new LinkedHashMap<>();
                choose.put("code", "CHOOSE_BRANCH");
                choose.put("branches", choices);
                return ResponseEntity.ok(choose);
            }
            Optional<Branch> picked = workBranches.stream().filter(b -> chosen.equals(b.getUid())).findFirst();
            if (picked.isEmpty()) {
                Map<String, Object> notYours = new LinkedHashMap<>();
                notYours.put("status", 403);
                notYours.put("code", "BRANCH_NOT_ALLOWED");
                return ResponseEntity.status(HttpStatus.FORBIDDEN).body(notYours);
            }
            if (user.getHomeBranch() == null || !picked.get().getUid().equals(user.getHomeBranch().getUid()))
                user.setActiveBranch(picked.get());
        }

        // Branch must be within its free/paid period to log in. ROOT users
        // and the platform's own ROOT branch are exempt - they're not a
        // paying customer branch. closeSubscription == null means an admin
        // hasn't configured a plan for this branch yet, which we treat as
        // unrestricted rather than locking brand new branches out before
        // anyone's had a chance to set one up.
        Branch branch = user.getBranch();
        // Main office (ROOT, DIRECTOR, STAFF) comes in to help, lapsed or not.
        boolean exempt = branchAccess.isMainOffice(user)
                || (branch != null && "ROOT".equalsIgnoreCase(branch.getBranchCode()));

        // A grace period keeps a branch working for a few days past its end
        // date rather than locking them out the same morning. Zero - the
        // default - is the old behaviour exactly.
        Integer graceDays = platformSettingService.current().getGracePeriodDays();
        LocalDate lockoutDate = LocalDate.now().minusDays(graceDays == null ? 0 : graceDays);

        // Blocked by the main office: nobody in the branch comes in.
        if (!exempt && branch != null && branch.isBlocked()) {
            Map<String, Object> blockedBody = new LinkedHashMap<>();
            blockedBody.put("status", 403);
            blockedBody.put("code", "BRANCH_BLOCKED");
            blockedBody.put("branchName", branch.getBranchName());
            blockedBody.put("reason", branch.getBlockedReason());
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(blockedBody);
        }

        // Commission billing with nothing owed: the next period opens by itself.
        if (branch != null && com.midland.bar.Setting.Mfumo.MfumoService.onCommission(branch))
            mfumoService.rollIfClear(branch);
        if (!exempt
                && branch != null
                && branch.getCloseSubscription() != null
                && branch.getCloseSubscription().isBefore(lockoutDate)) {
            // A code and the figures, deliberately no message: the wording a
            // customer reads belongs to the screen, which has it translated.
            // Sending one here would only get shown instead - in English, and
            // phrased like a service layer.
            Map<String, Object> expired = new LinkedHashMap<>();
            expired.put("status", 403);
            expired.put("code", "SUBSCRIPTION_EXPIRED");
            expired.put("branchName", branch.getBranchName());
            expired.put("monthlyAmount", branch.getSubscriptionAmount());
            // Paying by commission (owner, 2026-12-10): the Mfumo owed instead of months.
            if (com.midland.bar.Setting.Mfumo.MfumoService.onCommission(branch)) {
                expired.put("billingMode", "COMMISSION");
                expired.put("owed", Math.max(0, mfumoService.owed(branch)));
            }
            // Whether a payment was already tried, and how it went. Without
            // this the screen repeats "expired" after a declined payment and
            // says nothing about why paying did not help.
            expired.put("subscriptionStatus", branch.getSubscriptionStatus());
            expired.put("paymentFailure", branch.getLastPaymentFailure());
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(expired);
        }

        try {
            if (awaitingActivation) {
                user.setActivationAttempts(0);
            }
            user.setLastSeen(LocalDateTime.now());
            userRepository.save(user);
            String token = jwtTokenUtil.generateToken(user);
            Cookie cookie = new Cookie("bar_jwt_token", token);
            cookie.setHttpOnly(false);
            cookie.setPath("/");
            cookie.setMaxAge(60 * 60 * 24);
            cookie.setSecure(false);
            response.addCookie(cookie);
            return ResponseEntity.ok(Map.of("token", token));

        } catch (Exception e) {
            e.printStackTrace();
            return ResponseEntity
                    .status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body("Error in setting Token");
        }
    }

    /**
     * Returns a fresh token alongside the result. The one the caller is
     * holding still says the password must be changed, so without this they
     * would change it and then be locked out of everything by their own
     * now-stale token until they logged in again.
     */
    @PostMapping("/changePassword")
    public Response<Map<String, Object>> changePassword(@RequestBody DataDTO dataDTO){
        Response<User> result = userService.changePassword(dataDTO);
        if (result.getData() == null) {
            return new Response<>(result.getMessage());
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("uid", result.getData().getUid());
        body.put("token", jwtTokenUtil.generateToken(result.getData()));
        return new Response<>(body);
    }

    /**
     * The way out of the dead end: a branch whose subscription has lapsed
     * cannot log in, so it cannot reach the normal payment screen either.
     * This sits under /authentication (open by design) and re-checks the
     * credentials itself. It issues no token - paying is all it does.
     */
    @PostMapping("/paySubscription")
    public Response<Branch> paySubscription(@Valid @RequestBody ExpiredSubscriptionPaymentDTO dto) {
        return settingService.payExpiredSubscription(dto);
    }

    /** 429 with the minutes left - the screens say "too many tries, wait N minutes". */
    private static ResponseEntity<Map<String, Object>> tooManyAttempts(long minutes) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("status", 429);
        body.put("code", "TOO_MANY_ATTEMPTS");
        body.put("minutes", minutes);
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS).body(body);
    }
}
