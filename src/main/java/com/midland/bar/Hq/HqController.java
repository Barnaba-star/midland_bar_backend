package com.midland.bar.Hq;

import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * MidlandHQ's door into this system - server to server, X-HQ-Key only
 * (no user's login works here, and the JWT filter does not run on /hq/**).
 */
@RestController
@RequestMapping("/hq")
@RequiredArgsConstructor
public class HqController {

    private static final String KEY = "X-HQ-Key";

    private final HqKey hqKey;
    private final HqSummaryService summaryService;
    private final HqUserService userService;
    private final HqSubscriptionService subscriptionService;
    private final HqActivityService activityService;

    @GetMapping("/ping")
    public Map<String, Object> ping(@RequestHeader(value = KEY, required = false) String key) {
        hqKey.check(key);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("system", HqKey.SYSTEM);
        m.put("systemName", HqKey.SYSTEM_NAME);
        m.put("time", LocalDateTime.now().toString());
        return m;
    }

    @GetMapping("/branches")
    public List<Map<String, Object>> branches(@RequestHeader(value = KEY, required = false) String key) {
        hqKey.check(key);
        return userService.branches();
    }

    @GetMapping("/roles")
    public List<Map<String, Object>> roles(@RequestHeader(value = KEY, required = false) String key) {
        hqKey.check(key);
        return userService.roles();
    }

    /** Money per branch, from..to inclusive (at most a year). */
    @GetMapping("/summary")
    public Map<String, Object> summary(@RequestHeader(value = KEY, required = false) String key,
                                       @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                       @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        hqKey.check(key);
        if (to.isBefore(from) || ChronoUnit.DAYS.between(from, to) > 366)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "BAD_RANGE");
        return summaryService.summary(from, to);
    }

    /** Midland's income: subscription payments from..to inclusive, and every branch's subscription today. */
    @GetMapping("/subscriptions")
    public Map<String, Object> subscriptions(@RequestHeader(value = KEY, required = false) String key,
                                             @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                             @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        hqKey.check(key);
        if (to.isBefore(from) || ChronoUnit.DAYS.between(from, to) > 366)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "BAD_RANGE");
        return subscriptionService.subscriptions(from, to);
    }

    /** Every customer payment from..to inclusive (rows newest first, at most limit; totals cover all). */
    @GetMapping("/payments")
    public Map<String, Object> payments(@RequestHeader(value = KEY, required = false) String key,
                                        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                        @RequestParam(required = false) String branchCode,
                                        @RequestParam(defaultValue = "500") int limit) {
        hqKey.check(key);
        if (to.isBefore(from) || ChronoUnit.DAYS.between(from, to) > 366)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "BAD_RANGE");
        return activityService.payments(from, to, branchCode, limit);
    }

    /** The month's commission split per person (ROOT / DIRECTOR / STAFF), as the Payroll page. */
    @GetMapping("/payroll")
    public Map<String, Object> payroll(@RequestHeader(value = KEY, required = false) String key,
                                       @RequestParam(required = false) Integer year,
                                       @RequestParam(required = false) Integer month) {
        hqKey.check(key);
        if (month != null && (month < 1 || month > 12))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "BAD_MONTH");
        return activityService.payroll(year, month);
    }

    /** Errors this system recorded since a moment (error_logs), newest first. */
    @GetMapping("/errors")
    public Map<String, Object> errors(@RequestHeader(value = KEY, required = false) String key,
                                      @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime since,
                                      @RequestParam(defaultValue = "200") int limit) {
        hqKey.check(key);
        return activityService.errors(since, limit);
    }

    @GetMapping("/users")
    public List<Map<String, Object>> users(@RequestHeader(value = KEY, required = false) String key) {
        hqKey.check(key);
        return userService.users();
    }

    @GetMapping("/users/one")
    public Map<String, Object> user(@RequestHeader(value = KEY, required = false) String key,
                                    @RequestParam String username) {
        hqKey.check(key);
        return userService.user(username);
    }

    @GetMapping("/users/changes")
    public List<Map<String, Object>> changes(@RequestHeader(value = KEY, required = false) String key,
                                             @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime since) {
        hqKey.check(key);
        return userService.changes(since);
    }

    @PostMapping("/users/upsert")
    public Map<String, Object> upsert(@RequestHeader(value = KEY, required = false) String key,
                                      @RequestBody HqUserService.HqUserDTO body) {
        hqKey.check(key);
        return userService.upsert(body);
    }

    @PostMapping("/users/password")
    public Map<String, Object> password(@RequestHeader(value = KEY, required = false) String key,
                                        @RequestBody PasswordDTO body) {
        hqKey.check(key);
        return userService.password(body.username(), body.passwordHash(), body.mustChangePassword());
    }

    @PostMapping("/users/block")
    public Map<String, Object> block(@RequestHeader(value = KEY, required = false) String key,
                                     @RequestBody BlockDTO body) {
        hqKey.check(key);
        return userService.block(body.username(), Boolean.TRUE.equals(body.blocked()));
    }

    /** HQ's own refusals answer with their status and reason, not as a recorded 500. */
    @org.springframework.web.bind.annotation.ExceptionHandler(ResponseStatusException.class)
    public org.springframework.http.ResponseEntity<Map<String, Object>> refused(ResponseStatusException e) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("status", e.getStatusCode().value());
        m.put("code", e.getReason());
        return org.springframework.http.ResponseEntity.status(e.getStatusCode()).body(m);
    }

    public record PasswordDTO(String username, String passwordHash, Boolean mustChangePassword) {
    }

    public record BlockDTO(String username, Boolean blocked) {
    }
}
