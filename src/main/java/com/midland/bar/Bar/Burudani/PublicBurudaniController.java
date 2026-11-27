package com.midland.bar.Bar.Burudani;

import com.midland.bar.Utils.Responses.Response;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/** The bar's TV (no login - "/public/**"); the TV link's token is the key. */
@RestController
@RequestMapping("/public/burudani")
@RequiredArgsConstructor
public class PublicBurudaniController {
    private final BurudaniService service;

    @GetMapping("/{token}")
    public Response<Map<String, Object>> tv(@PathVariable String token) {
        return service.tv(token);
    }
}
