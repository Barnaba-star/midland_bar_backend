package com.midland.bar.Bar.Jicho;

import lombok.RequiredArgsConstructor;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.Map;
import java.util.Optional;

/** Mipangilio/Ripoti > Jicho: pairing code, computers, cameras + zones, cases - CEO, manager (and main office) only. */
@RestController
@RequestMapping("/bar/jicho")
@RequiredArgsConstructor
public class JichoController {

    private final JichoService service;

    @PreAuthorize("@authChecker.hasPermissionOrRoot('VIEW_REPORT')")
    @PostMapping("/pair-code")
    public Map<String, Object> pairCode() {
        service.requireBoss();
        return Map.of("data", service.newPairCode());
    }

    @PreAuthorize("@authChecker.hasPermissionOrRoot('VIEW_REPORT')")
    @GetMapping("/status")
    public Map<String, Object> status() {
        service.requireBoss();
        return Map.of("data", service.status());
    }

    @PreAuthorize("@authChecker.hasPermissionOrRoot('VIEW_REPORT')")
    @PostMapping("/devices/{uid}/remove")
    public Map<String, Object> removeDevice(@PathVariable String uid) {
        service.requireBoss();
        service.removeDevice(uid);
        return Map.of("data", true);
    }

    @PreAuthorize("@authChecker.hasPermissionOrRoot('VIEW_REPORT')")
    @PostMapping("/cameras")
    public Map<String, Object> saveCamera(@RequestBody Map<String, Object> body) {
        service.requireBoss();
        return Map.of("data", service.saveCamera(body));
    }

    @PreAuthorize("@authChecker.hasPermissionOrRoot('VIEW_REPORT')")
    @PostMapping("/cameras/{uid}/remove")
    public Map<String, Object> removeCamera(@PathVariable String uid) {
        service.requireBoss();
        service.removeCamera(uid);
        return Map.of("data", true);
    }

    @PreAuthorize("@authChecker.hasPermissionOrRoot('VIEW_REPORT')")
    @PostMapping("/cameras/{uid}/snapshot")
    public Map<String, Object> askSnapshot(@PathVariable String uid) {
        service.requireBoss();
        return Map.of("data", service.askSnapshot(uid));
    }

    @PreAuthorize("@authChecker.hasPermissionOrRoot('VIEW_REPORT')")
    @GetMapping("/cameras/{uid}/snapshot")
    public ResponseEntity<byte[]> snapshot(@PathVariable String uid) {
        service.requireBoss();
        return picture(service.cameraSnapshot(uid));
    }

    /** "Huyu ni ...": a person on the camera picture is this staff today (staffUid empty = si mhudumu). */
    @PreAuthorize("@authChecker.hasPermissionOrRoot('VIEW_REPORT')")
    @PostMapping("/cameras/{uid}/who")
    public Map<String, Object> who(@PathVariable String uid, @RequestBody Map<String, Object> body) {
        service.requireBoss();
        return Map.of("data", service.who(uid, body));
    }

    @PreAuthorize("@authChecker.hasPermissionOrRoot('VIEW_REPORT')")
    @GetMapping("/events")
    public Map<String, Object> events(@RequestParam(value = "from", required = false) String from,
                                      @RequestParam(value = "to", required = false) String to,
                                      @RequestParam(value = "cases", required = false, defaultValue = "false") boolean cases) {
        service.requireBoss();
        return Map.of("data", service.eventList(from == null || from.isBlank() ? null : LocalDate.parse(from),
                to == null || to.isBlank() ? null : LocalDate.parse(to), cases));
    }

    @PreAuthorize("@authChecker.hasPermissionOrRoot('VIEW_REPORT')")
    @GetMapping("/events/{uid}/image")
    public ResponseEntity<byte[]> eventImage(@PathVariable String uid) {
        service.requireBoss();
        return picture(service.eventImage(uid));
    }

    @PreAuthorize("@authChecker.hasPermissionOrRoot('VIEW_REPORT')")
    @PostMapping("/events/{uid}/verdict")
    public Map<String, Object> verdict(@PathVariable String uid, @RequestBody Map<String, Object> body) {
        service.requireBoss();
        Object v = body.get("verdict");
        return Map.of("data", service.verdict(uid, v == null ? null : v.toString()));
    }

    /** "Chukua video": 10 seconds before this moment and 10 after it. */
    @PreAuthorize("@authChecker.hasPermissionOrRoot('VIEW_REPORT')")
    @PostMapping("/cameras/{uid}/video")
    public Map<String, Object> askVideo(@PathVariable String uid) {
        service.requireVideoBoss();
        return Map.of("data", service.askVideo(uid));
    }

    /** As a Resource, so a player may ask for parts of it (Range). */
    @PreAuthorize("@authChecker.hasPermissionOrRoot('VIEW_REPORT')")
    @GetMapping("/videos/{uid}")
    public ResponseEntity<Resource> video(@PathVariable String uid) {
        service.requireVideoBoss();
        return service.video(uid).map(f -> ResponseEntity.ok().contentType(MediaType.parseMediaType("video/mp4"))
                        .cacheControl(CacheControl.noStore()).body((Resource) new ByteArrayResource(f.getData())))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @PreAuthorize("@authChecker.hasPermissionOrRoot('VIEW_REPORT')")
    @PostMapping("/videos/{uid}/remove")
    public Map<String, Object> removeVideo(@PathVariable String uid) {
        service.requireVideoBoss();
        service.removeVideo(uid);
        return Map.of("data", true);
    }

    static ResponseEntity<byte[]> picture(Optional<StoredFile> f) {
        return f.map(x -> ResponseEntity.ok().contentType(MediaType.IMAGE_JPEG)
                        .cacheControl(CacheControl.noStore()).body(x.getData()))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }
}
