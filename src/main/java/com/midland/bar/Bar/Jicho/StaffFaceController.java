package com.midland.bar.Bar.Jicho;

import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.Map;

/** Nyuso za wahudumu - CEO, manager (and main office) only. */
@RestController
@RequestMapping("/bar/jicho/faces")
@RequiredArgsConstructor
public class StaffFaceController {

    private final StaffFaceService service;
    private final JichoService jicho;

    @PreAuthorize("@authChecker.hasPermissionOrRoot('VIEW_REPORT')")
    @GetMapping
    public Map<String, Object> list() {
        jicho.requireBoss();
        return Map.of("data", service.list());
    }

    @PreAuthorize("@authChecker.hasPermissionOrRoot('VIEW_REPORT')")
    @PostMapping("/{staffUid}/consent")
    public Map<String, Object> consent(@PathVariable String staffUid, @RequestBody Map<String, Object> body) {
        jicho.requireBoss();
        Object a = body == null ? null : body.get("agreed");
        return Map.of("data", service.consent(staffUid, a != null && Boolean.parseBoolean(a.toString())));
    }

    @PreAuthorize("@authChecker.hasPermissionOrRoot('VIEW_REPORT')")
    @PostMapping(value = "/{staffUid}/photos", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Map<String, Object> addFace(@PathVariable String staffUid, @RequestParam("file") MultipartFile file) {
        jicho.requireBoss();
        return Map.of("data", service.addFace(staffUid, file));
    }

    @PreAuthorize("@authChecker.hasPermissionOrRoot('VIEW_REPORT')")
    @PostMapping("/photos/{faceUid}/remove")
    public Map<String, Object> removeFace(@PathVariable String faceUid) {
        jicho.requireBoss();
        return Map.of("data", service.removeFace(faceUid));
    }

    @PreAuthorize("@authChecker.hasPermissionOrRoot('VIEW_REPORT')")
    @GetMapping("/photos/{faceUid}")
    public ResponseEntity<byte[]> face(@PathVariable String faceUid) {
        jicho.requireBoss();
        return service.faceFile(faceUid)
                .map(f -> ResponseEntity.ok()
                        .contentType(MediaType.parseMediaType(type(f)))
                        .cacheControl(CacheControl.noStore())
                        .body(f.getData()))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    private static String type(StoredFile f) {
        return f.getContentType() == null ? "image/jpeg" : f.getContentType();
    }
}
