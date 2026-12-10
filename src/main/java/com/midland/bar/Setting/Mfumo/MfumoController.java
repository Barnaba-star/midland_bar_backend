package com.midland.bar.Setting.Mfumo;

import com.midland.bar.Utils.Responses.Response;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/** Mfumo - BaronixTZ's commission per branch (owner, 2026-12-10). */
@RestController
@RequestMapping("/mfumo")
@RequiredArgsConstructor
public class MfumoController {

    private final MfumoService service;

    /** Any signed-in user: the branch's Mfumo %, for the commission form. */
    @GetMapping("/mine")
    public Response<Map<String, Object>> mine() {
        return service.mine();
    }

    @PreAuthorize("@authChecker.hasPermissionOrRoot('BLOCK_BRANCH')")
    @GetMapping("/branches")
    public Response<List<Map<String, Object>>> list(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                                    @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return service.list(from, to);
    }

    @PreAuthorize("@authChecker.hasPermissionOrRoot('BLOCK_BRANCH')")
    @PostMapping("/branch/{branchUid}")
    public Response<Map<String, Object>> set(@PathVariable String branchUid, @RequestBody Map<String, Integer> body) {
        return service.set(branchUid, body == null ? null : body.get("percent"));
    }
}
