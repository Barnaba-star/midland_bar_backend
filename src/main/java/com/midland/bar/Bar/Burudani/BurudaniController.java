package com.midland.bar.Bar.Burudani;

import com.midland.bar.Utils.Responses.Response;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/** POS Setting > Burudani TV - the same permissions as Meza & QR. */
@RestController
@RequestMapping("/bar/burudani")
@RequiredArgsConstructor
public class BurudaniController {
    private final BurudaniService service;

    @PreAuthorize("@authChecker.hasPermissionOrRoot('VIEW_SERVICE')")
    @GetMapping
    public Response<Map<String, Object>> settings() {
        return service.settings();
    }

    @PreAuthorize("@authChecker.hasPermissionOrRoot('SAVE_SERVICE')")
    @PostMapping
    public Response<Map<String, Object>> save(@RequestBody Map<String, Object> body) {
        return service.save(body);
    }

    @PreAuthorize("@authChecker.hasPermissionOrRoot('SAVE_SERVICE')")
    @PostMapping("/newLink")
    public Response<Map<String, Object>> newLink() {
        return service.newLink();
    }

    @PreAuthorize("@authChecker.hasPermissionOrRoot('SAVE_SERVICE')")
    @GetMapping("/leagues")
    public Response<Map<String, Object>> leagues(@RequestParam(required = false) String q) {
        return service.leagues(q);
    }

    @PreAuthorize("@authChecker.hasPermissionOrRoot('VIEW_SERVICE')")
    @GetMapping("/preview")
    public Response<Map<String, Object>> preview() {
        return service.preview();
    }
}
