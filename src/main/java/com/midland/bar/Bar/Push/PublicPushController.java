package com.midland.bar.Bar.Push;

import com.midland.bar.Utils.Responses.Response;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * A phone with no waiter signed in (signed out, or someone else's login)
 * takes itself off the push list - no login needed, the Firebase token is
 * the phone's own secret (owner, 2026-11-16).
 */
@RestController
@RequestMapping("/public/push")
@RequiredArgsConstructor
public class PublicPushController {
    private final PushService pushService;

    @PostMapping("/unregister")
    public Response<Map<String, Object>> unregister(@RequestBody Map<String, String> body) {
        String token = body == null ? null : body.get("token");
        if (token != null && !token.isBlank() && token.length() <= 400) pushService.unregister(token.trim());
        return new Response<>(Map.of("registered", false));
    }
}
