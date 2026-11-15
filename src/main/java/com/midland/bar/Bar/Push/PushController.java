package com.midland.bar.Bar.Push;

import com.midland.bar.Config.Security.LoggerUser;
import com.midland.bar.Config.Security.StaffSession;
import com.midland.bar.Utils.Responses.Response;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/** A waiter's phone signs up for (or out of) the push alarm (owner, 2026-11-15). */
@RestController
@RequestMapping("/bar/push")
@RequiredArgsConstructor
public class PushController {
    private final PushService pushService;

    /** {token, staffUid}: a code + PIN session always rings for its own waiter. */
    @PostMapping("/register")
    public Response<Map<String, Object>> register(@RequestBody Map<String, String> body) {
        String token = body == null ? null : body.get("token");
        if (token == null || token.isBlank() || token.length() > 400)
            return new Response<>("TOKEN_REQUIRED");
        String own = StaffSession.staffUid();
        String staffUid = own != null ? own : body.get("staffUid");
        if (staffUid == null || staffUid.isBlank())
            return new Response<>("STAFF_REQUIRED");
        pushService.register(token.trim(), LoggerUser.getBranchUIDOrMain(), staffUid.trim(), LoggerUser.getEmail());
        return new Response<>(Map.of("registered", true, "push", pushService.ready()));
    }

    @PostMapping("/unregister")
    public Response<Map<String, Object>> unregister(@RequestBody Map<String, String> body) {
        String token = body == null ? null : body.get("token");
        if (token != null && !token.isBlank()) pushService.unregister(token.trim());
        return new Response<>(Map.of("registered", false));
    }
}
