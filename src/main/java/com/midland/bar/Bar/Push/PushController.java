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

    /**
     * {token}: only a waiter signed in with their own code + PIN rings on this
     * phone (owner, 2026-11-16: a manager's / customer's phone must not ring for
     * a waiter). Any other sign-in takes the phone off the list.
     */
    @PostMapping("/register")
    public Response<Map<String, Object>> register(@RequestBody Map<String, String> body) {
        String token = body == null ? null : body.get("token");
        if (token == null || token.isBlank() || token.length() > 400)
            return new Response<>("TOKEN_REQUIRED");
        String own = StaffSession.staffUid();
        if (own == null || own.isBlank()) {
            pushService.unregister(token.trim());
            return new Response<>(Map.of("registered", false, "push", pushService.ready()));
        }
        pushService.register(token.trim(), LoggerUser.getBranchUIDOrMain(), own, LoggerUser.getEmail());
        return new Response<>(Map.of("registered", true, "push", pushService.ready()));
    }

    /**
     * {token}: the CEO's phone rings when a payout waits for approval (owner,
     * 2026-12-07). Anyone else is taken off the list.
     */
    @PostMapping("/registerApprover")
    public Response<Map<String, Object>> registerApprover(@RequestBody Map<String, String> body) {
        String token = body == null ? null : body.get("token");
        if (token == null || token.isBlank() || token.length() > 400)
            return new Response<>("TOKEN_REQUIRED");
        String own = StaffSession.staffUid();
        if ((own != null && !own.isBlank()) || !com.midland.bar.Bar.Approval.SpendApproval.isApprover()
                || LoggerUser.getBranchUID() == null) {
            pushService.unregister(token.trim());
            return new Response<>(Map.of("registered", false, "push", pushService.ready()));
        }
        pushService.registerApprover(token.trim(), LoggerUser.getBranchUID(), LoggerUser.getUser().getUid(), LoggerUser.getEmail());
        return new Response<>(Map.of("registered", true, "push", pushService.ready()));
    }

    @PostMapping("/unregister")
    public Response<Map<String, Object>> unregister(@RequestBody Map<String, String> body) {
        String token = body == null ? null : body.get("token");
        if (token != null && !token.isBlank()) pushService.unregister(token.trim());
        return new Response<>(Map.of("registered", false));
    }
}
