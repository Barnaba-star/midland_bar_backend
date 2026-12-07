package com.midland.bar.Bar.Approval;

import com.midland.bar.Utils.Responses.Response;
import com.midland.bar.Utils.Responses.ResponseList;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/** Malipo yanayosubiri idhini ya CEO (owner, 2026-12-07). */
@RestController
@RequestMapping("/bar/spendRequests")
@RequiredArgsConstructor
public class SpendApprovalController {

    private final SpendApprovalService service;

    /** The cashier / accountant asks: {kind: SPEND|PURCHASE, uid, amount, description, method, weekDate?}. */
    @PreAuthorize("@authChecker.hasPermissionOrRoot('SAVE_EXPENSES') or @authChecker.hasPermissionOrRoot('SAVE_STOCK_AND_PURCHASE')")
    @PostMapping
    public Response<SpendRequest> request(@RequestBody Map<String, Object> body) {
        return service.request(body);
    }

    @PreAuthorize("@authChecker.hasPermissionOrRoot('VIEW_REPORT') or @authChecker.hasPermissionOrRoot('SAVE_EXPENSES') or @authChecker.hasPermissionOrRole('VIEW_EXPENSES', 'CEO', 'DIRECTOR', 'ADMIN')")
    @GetMapping
    public ResponseList<SpendRequest> list() {
        return service.list();
    }

    /** CEO and main office only: checked in the service (SpendApproval.isApprover). */
    @PreAuthorize("isAuthenticated()")
    @PostMapping("/{uid}/approve")
    public Response<SpendRequest> approve(@PathVariable String uid, @RequestBody(required = false) Map<String, Object> body) {
        return service.approve(uid, body);
    }

    /** CEO and main office only: checked in the service (SpendApproval.isApprover). */
    @PreAuthorize("isAuthenticated()")
    @PostMapping("/{uid}/reject")
    public Response<SpendRequest> reject(@PathVariable String uid, @RequestBody(required = false) Map<String, Object> body) {
        return service.reject(uid, body);
    }
}
