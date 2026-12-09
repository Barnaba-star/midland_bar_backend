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

    @GetMapping("/{token}")
    public Response<Map<String, Object>> page(@PathVariable String token) {
        return service.page(token).map(Response::new).orElseGet(() -> new Response<>("Link hii haipo - muulize mhudumu au mhasibu."));
    }
}
