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
}
