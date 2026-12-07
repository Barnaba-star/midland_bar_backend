package com.midland.bar.DataCare;

import com.midland.bar.Config.Security.AuthChecker;
import com.midland.bar.Config.Security.LoggerUser;
import com.midland.bar.Utils.Responses.Response;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;

/** Mipangilio > Hifadhi > Utunzaji wa data - ROOT only (owner, 2026-12-07). */
@RestController
@RequestMapping("/dataCare")
@RequiredArgsConstructor
public class DataCareController {

    private final DataCareService service;
    private final ArchiveService archive;
    private final HousekeepingService housekeeping;
    private final AuthChecker authChecker;

    private boolean root() {
        return Boolean.TRUE.equals(authChecker.hasPermissionOrRoot("ROOT"));
    }

    private static String who() {
        try {
            return LoggerUser.getEmail();
        } catch (RuntimeException e) {
            return "?";
        }
    }

    @PreAuthorize("isAuthenticated()")
    @GetMapping("/usage")
    public Response<Map<String, Object>> usage() {
        return root() ? new Response<>(service.usage()) : new Response<>("ROOT_ONLY");
    }

    @PreAuthorize("isAuthenticated()")
    @PostMapping("/settings")
    public Response<DataCareSetting> settings(@RequestBody Map<String, Object> body) {
        return root() ? new Response<>(service.save(body)) : new Response<>("ROOT_ONLY");
    }

    @PreAuthorize("isAuthenticated()")
    @PostMapping("/housekeeping")
    public Response<Map<String, Object>> housekeep() {
        return root() ? new Response<>(housekeeping.run()) : new Response<>("ROOT_ONLY");
    }

    /** {before?: yyyy-MM-dd, dryRun: true|false}; no date = by the live months. */
    @PreAuthorize("isAuthenticated()")
    @PostMapping("/archive/{branchUid}")
    public Response<Map<String, Object>> archive(@PathVariable String branchUid, @RequestBody Map<String, Object> body) {
        if (!root())
            return new Response<>("ROOT_ONLY");
        LocalDate cut = body.get("before") == null || body.get("before").toString().isBlank()
                ? service.oldCutoff() : LocalDate.parse(body.get("before").toString());
        if (cut.isAfter(LocalDate.now().plusDays(1)))
            return new Response<>("BAD_DATE");
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("before", cut);
        try {
            if (!Boolean.FALSE.equals(body.get("dryRun"))) {
                out.put("rows", archive.count(branchUid, cut));
                return new Response<>(out);
            }
            ArchiveBatch b = archive.archive(branchUid, cut, "MANUAL", who());
            out.put("batch", b);
            return new Response<>(out);
        } catch (IllegalArgumentException | IllegalStateException e) {
            return new Response<>(e.getMessage());
        } catch (Exception e) {
            return new Response<>("ARCHIVE_FAILED: " + e.getMessage());
        }
    }

    @PreAuthorize("isAuthenticated()")
    @PostMapping("/restore/{batchUid}")
    public Response<Map<String, Object>> restore(@PathVariable String batchUid) {
        if (!root())
            return new Response<>("ROOT_ONLY");
        try {
            return new Response<>(Map.of("rows", archive.restore(batchUid, who())));
        } catch (IllegalArgumentException | IllegalStateException e) {
            return new Response<>(e.getMessage());
        } catch (Exception e) {
            return new Response<>("RESTORE_FAILED: " + e.getMessage());
        }
    }

    @PreAuthorize("isAuthenticated()")
    @GetMapping("/oldTotals/{branchUid}")
    public Response<Map<String, Object>> oldTotals(@PathVariable String branchUid,
                                                   @RequestParam(required = false) String from,
                                                   @RequestParam(required = false) String to) {
        if (!root())
            return new Response<>("ROOT_ONLY");
        LocalDate f = from == null ? LocalDate.of(2000, 1, 1) : LocalDate.parse(from);
        LocalDate t = to == null ? LocalDate.now() : LocalDate.parse(to);
        return new Response<>(archive.oldTotals(branchUid, f, t));
    }
}
