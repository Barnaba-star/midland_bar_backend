package com.midland.bar.Bar.Area;

import com.midland.bar.Bar.Model.SalesOpened;
import com.midland.bar.Bar.Table.BarTable;
import com.midland.bar.Utils.Responses.Response;
import com.midland.bar.Utils.Responses.ResponseList;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/*
 AREAS WITH THEIR OWN PRICES (owner, 2026-12-03). Areas and their prices are
 set by MANAGE_AREAS (CEO, MANAGER); anyone selling sees them and puts a bill
 in one. The table QR picks the area by itself.
 */
@RestController
@RequestMapping("/bar")
@RequiredArgsConstructor
public class AreaController {

    private final AreaService areaService;

    @PreAuthorize("@authChecker.hasPermissionOrRoot('VIEW_SALES')")
    @GetMapping("/areas")
    public ResponseList<BarArea> list() {
        return areaService.list();
    }

    @PreAuthorize("@authChecker.hasPermissionOrRoot('MANAGE_AREAS')")
    @PostMapping("/areas")
    public Response<BarArea> create(@RequestBody Map<String, String> body) {
        return areaService.save(null, body.get("name"));
    }

    @PreAuthorize("@authChecker.hasPermissionOrRoot('MANAGE_AREAS')")
    @PostMapping("/areas/{uid}")
    public Response<BarArea> rename(@PathVariable String uid, @RequestBody Map<String, String> body) {
        return areaService.save(uid, body.get("name"));
    }

    @PreAuthorize("@authChecker.hasPermissionOrRoot('MANAGE_AREAS')")
    @PostMapping("/areas/{uid}/delete")
    public Response<Boolean> remove(@PathVariable String uid) {
        return areaService.remove(uid);
    }

    /** serviceUid -> {areaUid: price}, for the service list and the till. */
    @PreAuthorize("@authChecker.hasPermissionOrRoot('VIEW_SALES') or @authChecker.hasPermissionOrRoot('VIEW_SERVICE')")
    @GetMapping("/areas/prices")
    public Response<Map<String, Map<String, Integer>>> prices() {
        return areaService.prices();
    }

    /** Body {areaUid: price}; 0 or null takes that area's price off. */
    @PreAuthorize("@authChecker.hasPermissionOrRoot('MANAGE_AREAS')")
    @PostMapping("/areas/prices/{serviceUid}")
    public Response<Map<String, Integer>> setPrices(@PathVariable String serviceUid, @RequestBody Map<String, Integer> body) {
        return areaService.setPrices(serviceUid, body);
    }

    /** The customer moved to another area; body {areaUid} (blank = Kawaida). */
    @PreAuthorize("@authChecker.hasPermissionOrRoot('SAVE_SALES')")
    @PostMapping("/bills/{uid}/area")
    public Response<SalesOpened> moveBill(@PathVariable String uid, @RequestBody Map<String, String> body) {
        return areaService.moveBill(uid, body.get("areaUid"));
    }

    @PreAuthorize("@authChecker.hasPermissionOrRoot('SAVE_SERVICE') or @authChecker.hasPermissionOrRoot('MANAGE_AREAS')")
    @PostMapping("/tables/{uid}/area")
    public Response<BarTable> tableArea(@PathVariable String uid, @RequestBody Map<String, String> body) {
        return areaService.setTableArea(uid, body.get("areaUid"));
    }

    /** The area a waiter serves; body {areaUid} (blank = asked each time). */
    @PreAuthorize("@authChecker.hasPermissionOrRoot('MANAGE_AREAS') or @authChecker.hasPermissionOrRoot('SAVE_STAFF')")
    @PostMapping("/staff/{uid}/area")
    public Response<com.midland.bar.Bar.Model.BarStaff> staffArea(@PathVariable String uid, @RequestBody Map<String, String> body) {
        return areaService.setStaffArea(uid, body.get("areaUid"));
    }

    @PreAuthorize("@authChecker.hasPermissionOrRoot('VIEW_REPORT')")
    @GetMapping("/areas/report/{filter}")
    public ResponseList<Map<String, Object>> report(@PathVariable String filter) {
        return areaService.report(filter);
    }
}
