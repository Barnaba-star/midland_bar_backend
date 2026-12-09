package com.midland.bar.Bar.Referrer;

import com.midland.bar.Bar.Model.SalesOpened;
import com.midland.bar.Utils.Responses.Response;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/** Bodaboda codes at Staff Sell (owner, 2026-12-07). */
@RestController
@RequestMapping("/bar/bodaboda")
@RequiredArgsConstructor
public class ReferrerController {

    private final ReferrerService service;
    private final com.midland.bar.Bar.Service.BarService barService;

    @PreAuthorize("@authChecker.hasPermissionOrRoot('SAVE_SALES')")
    @GetMapping("/code/{code}")
    public Response<Map<String, Object>> find(@PathVariable String code) {
        return service.find(code);
    }

    /** {name, phone, idNumber?}: his code, new or the one he already has. */
    @PreAuthorize("@authChecker.hasPermissionOrRoot('SAVE_SALES')")
    @PostMapping("/register")
    public Response<Map<String, Object>> register(@RequestBody Map<String, String> body) {
        return service.register(body);
    }

    /** {code}: on the bill; half of its waiter's commission is his. */
    @PreAuthorize("@authChecker.hasPermissionOrRoot('SAVE_SALES')")
    @PostMapping("/bill/{billUid}")
    public Response<SalesOpened> attach(@PathVariable String billUid, @RequestBody Map<String, String> body) {
        return service.attach(billUid, body == null ? null : body.get("code"));
    }

    @PreAuthorize("@authChecker.hasPermissionOrRoot('VIEW_USER') or @authChecker.hasPermissionOrRoot('PAY_STAFF') or @authChecker.hasPermissionOrRoot('VIEW_REPORT')")
    @GetMapping
    public Response<List<Map<String, Object>>> list() {
        return service.list();
    }

    /** His own page's link (/agent/{token}) and phone, to send him by WhatsApp. */
    @PreAuthorize("@authChecker.hasPermissionOrRoot('PAY_STAFF') or @authChecker.hasPermissionOrRoot('VIEW_REPORT')")
    @GetMapping("/{uid}/link")
    public Response<Map<String, Object>> link(@PathVariable String uid) {
        return service.link(uid);
    }

    /** ?filter=THIS_WEEK|...: the bills his code was on and his share of each. */
    @PreAuthorize("@authChecker.hasPermissionOrRoot('PAY_STAFF') or @authChecker.hasPermissionOrRoot('VIEW_REPORT')")
    @GetMapping("/{uid}/bills")
    public Response<List<Map<String, Object>>> bills(@PathVariable String uid, @RequestParam(required = false) String filter) {
        return barService.referrerBills(uid, filter);
    }
}
