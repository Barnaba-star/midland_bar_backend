package com.midland.bar.Bar.Referrer;

import com.midland.bar.Utils.Responses.Response;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/** An agent's own page, open to whoever has his link (owner, 2026-12-09). */
@RestController
@RequestMapping("/public/agent")
@RequiredArgsConstructor
public class AgentPublicController {

    private final AgentNoticeService service;

    /** {code, phone}: his own sign-in - his page's token (owner, 2026-12-10). */
    @PostMapping("/login")
    public Response<Map<String, Object>> login(@RequestBody Map<String, String> body, jakarta.servlet.http.HttpServletRequest req) {
        String fwd = req.getHeader("X-Forwarded-For");
        String ip = fwd != null && !fwd.isBlank() ? fwd.split(",")[0].trim() : req.getRemoteAddr();
        Map<String, Object> r = service.login(body == null ? null : body.get("code"), body == null ? null : body.get("phone"), ip);
        return r.containsKey("token") ? new Response<>(r) : new Response<>((String) r.get("error"));
    }

    /** His page as an icon on his phone's home screen. */
    @GetMapping(value = "/{token}/manifest.webmanifest", produces = "application/manifest+json")
    public org.springframework.http.ResponseEntity<Map<String, Object>> manifest(@PathVariable String token) {
        return service.manifest(token).map(org.springframework.http.ResponseEntity::ok)
                .orElseGet(() -> org.springframework.http.ResponseEntity.notFound().build());
    }

    @GetMapping("/{token}")
    public Response<Map<String, Object>> page(@PathVariable String token) {
        return service.page(token).map(Response::new).orElseGet(() -> new Response<>("Link hii haipo - muulize mhudumu au mhasibu."));
    }
}
