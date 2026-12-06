package com.midland.bar.Bar.StoreLocation;

import com.midland.bar.Utils.Responses.Response;
import com.midland.bar.Utils.Responses.ResponseList;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/* Setting > Zaidi > Store (owner, 2026-12-05): where the branch keeps its goods. */
@RestController
@RequestMapping("/bar")
@RequiredArgsConstructor
public class StoreLocationController {

    private final StoreLocationService service;
    private final StoreHandoverService handoverService;

    @PreAuthorize("@authChecker.hasPermissionOrRoot('VIEW_STORE')")
    @GetMapping("/storeLocations")
    public ResponseList<StoreLocation> list() {
        return service.list();
    }

    @PreAuthorize("@authChecker.hasPermissionOrRoot('SAVE_STORE')")
    @PostMapping("/storeLocations")
    public Response<StoreLocation> create(@RequestBody Map<String, String> body) {
        return service.save(null, body);
    }

    @PreAuthorize("@authChecker.hasPermissionOrRoot('SAVE_STORE')")
    @PostMapping("/storeLocations/{uid}")
    public Response<StoreLocation> update(@PathVariable String uid, @RequestBody Map<String, String> body) {
        return service.save(uid, body);
    }

    @PreAuthorize("@authChecker.hasPermissionOrRoot('DELETE_STORE')")
    @PostMapping("/storeLocations/{uid}/delete")
    public Response<Boolean> remove(@PathVariable String uid) {
        return service.remove(uid);
    }

    /** Gawa mzigo: an item's stock in each store (Main Store = the rest). */
    @PreAuthorize("@authChecker.hasPermissionOrRoot('VIEW_STORE')")
    @GetMapping("/storeLocations/stock/{serviceUid}")
    public Response<Map<String, Object>> split(@PathVariable String serviceUid) {
        return service.split(serviceUid);
    }

    @PreAuthorize("@authChecker.hasPermissionOrRoot('SAVE_STORE')")
    @PostMapping("/storeLocations/stock/{serviceUid}")
    public Response<Map<String, Object>> setSplit(@PathVariable String serviceUid, @RequestBody Map<String, Integer> body) {
        return service.setSplit(serviceUid, body);
    }

    /** Oda za wahudumu > Ripoti > Kwa store: each store given, sold, left (owner, 2026-12-07). */
    @PreAuthorize("@authChecker.hasPermissionOrRoot('RECEIVE_ORDERS') or @authChecker.hasPermissionOrRoot('VIEW_ORDERS') or @authChecker.hasPermissionOrRoot('VIEW_STORE')")
    @GetMapping("/storeLocations/report/{filter}")
    public Response<Map<String, Object>> report(@PathVariable String filter) {
        return service.report(filter);
    }

    /** Setting > Watumiaji: which stores each user looks after. */
    @PreAuthorize("@authChecker.hasPermissionOrRoot('VIEW_STORE') or @authChecker.hasPermissionOrRoot('VIEW_USER')")
    @GetMapping("/storeLocations/keepers")
    public Response<Map<String, java.util.List<Map<String, Object>>>> keepers() {
        return service.keepers();
    }

    /** Kabidhi store: {"stores": [storeUid...]} - the user's stores, replaced. */
    @PreAuthorize("@authChecker.hasPermissionOrRole('SAVE_STORE', 'CEO', 'DIRECTOR', 'ADMIN', 'MANAGER')")
    @PostMapping("/storeLocations/keepers/{userUid}")
    public Response<java.util.List<Map<String, Object>>> setKeeper(@PathVariable String userUid, @RequestBody Map<String, java.util.List<String>> body) {
        return service.setKeeper(userUid, body == null ? null : body.get("stores"));
    }

    /** Oda za wahudumu > Hesabu store: the keeper's count sheet. */
    @PreAuthorize("@authChecker.hasPermissionOrRoot('RECEIVE_ORDERS') or @authChecker.hasPermissionOrRoot('VIEW_ORDERS')")
    @GetMapping("/storeHandover/sheet")
    public Response<Map<String, Object>> handoverSheet() {
        return handoverService.sheet();
    }

    /** Tuma makabidhiano: {counts: {serviceUid: units}, note}. */
    @PreAuthorize("@authChecker.hasPermissionOrRoot('RECEIVE_ORDERS') or @authChecker.hasPermissionOrRoot('VIEW_ORDERS')")
    @PostMapping("/storeHandover")
    public Response<StoreHandover> sendHandover(@RequestBody Map<String, Object> body) {
        return handoverService.send(body);
    }

    /** Ripoti > Makabidhiano ya Store (manager). */
    @PreAuthorize("@authChecker.hasPermissionOrRole('VIEW_STORE', 'CEO', 'DIRECTOR', 'ADMIN', 'MANAGER')")
    @GetMapping("/storeHandover/list/{filter}")
    public Response<java.util.List<Map<String, Object>>> handovers(@PathVariable String filter) {
        return handoverService.list(filter);
    }

    /** Thibitisha makabidhiano: the stock is set to what the keeper counted. */
    @PreAuthorize("@authChecker.hasPermissionOrRole('SAVE_STORE', 'CEO', 'DIRECTOR', 'ADMIN', 'MANAGER')")
    @PostMapping("/storeHandover/{uid}/confirm")
    public Response<StoreHandover> confirmHandover(@PathVariable String uid, @RequestBody(required = false) Map<String, Object> body) {
        return handoverService.confirm(uid, body);
    }
}
