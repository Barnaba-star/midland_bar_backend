package com.midland.bar.Bar.Jicho;

import com.midland.bar.Utils.Exceptions.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.Map;
import java.util.function.Function;

/**
 * The Jicho computer of a branch (no user login). Pairing takes a 6-digit code from a boss;
 * after that every call carries X-Jicho-Key, the key decides the branch. See Jicho/PROTOCOL.md.
 */
@RestController
@RequestMapping("/public/jicho")
@RequiredArgsConstructor
public class PublicJichoController {

    private final JichoService service;

    @PostMapping("/pair")
    public ResponseEntity<?> pair(@RequestBody Map<String, Object> body) {
        try {
            return ResponseEntity.ok(service.pair(body));
        } catch (BusinessException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    @GetMapping("/config")
    public ResponseEntity<?> config(@RequestHeader(value = "X-Jicho-Key", required = false) String key) {
        return as(key, service::config);
    }

    @PostMapping("/heartbeat")
    public ResponseEntity<?> heartbeat(@RequestHeader(value = "X-Jicho-Key", required = false) String key,
                                       @RequestBody(required = false) Map<String, Object> body) {
        return as(key, d -> service.heartbeat(d, body == null ? Map.of() : body));
    }

    @PostMapping("/events")
    public ResponseEntity<?> event(@RequestHeader(value = "X-Jicho-Key", required = false) String key,
                                   @RequestParam("meta") String meta,
                                   @RequestParam(value = "image", required = false) MultipartFile image) {
        return as(key, d -> service.event(d, meta, image));
    }

    @PostMapping("/snapshot")
    public ResponseEntity<?> snapshot(@RequestHeader(value = "X-Jicho-Key", required = false) String key,
                                      @RequestParam("meta") String meta,
                                      @RequestParam(value = "image", required = false) MultipartFile image) {
        return as(key, d -> service.snapshot(d, meta, image));
    }

    /** 10 s before + 10 s after a case or a boss's request. */
    @PostMapping("/video")
    public ResponseEntity<?> video(@RequestHeader(value = "X-Jicho-Key", required = false) String key,
                                   @RequestParam("meta") String meta,
                                   @RequestParam("video") MultipartFile video) {
        return as(key, d -> service.keepVideo(d, meta, video));
    }

    @GetMapping("/staff/{faceUid}")
    public ResponseEntity<byte[]> staffFace(@RequestHeader(value = "X-Jicho-Key", required = false) String key,
                                            @PathVariable String faceUid) {
        return service.device(key).map(d -> JichoController.picture(service.staffFace(d, faceUid)))
                .orElseGet(() -> ResponseEntity.status(401).build());
    }

    /** A staff's clothes of today, cut from the camera picture ("Huyu ni ..."). */
    @GetMapping("/staff/look/{lookUid}")
    public ResponseEntity<byte[]> staffLook(@RequestHeader(value = "X-Jicho-Key", required = false) String key,
                                            @PathVariable String lookUid) {
        return service.device(key).map(d -> JichoController.picture(service.staffLook(d, lookUid)))
                .orElseGet(() -> ResponseEntity.status(401).build());
    }

    private ResponseEntity<?> as(String key, Function<JichoDevice, Object> work) {
        return service.device(key).<ResponseEntity<?>>map(d -> {
            try {
                return ResponseEntity.ok(work.apply(d));
            } catch (BusinessException e) {
                return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
            }
        }).orElseGet(() -> ResponseEntity.status(401).body(Map.of("message", "Jicho haijulikani - unganisha upya")));
    }
}
