package com.midland.bar.Notification.Push;

import com.midland.bar.Config.Security.LoggerUser;
import com.midland.bar.Utils.Responses.Response;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/** The signed-in user's phone joins or leaves their notices. */
@RestController
@RequestMapping("/notification/phones")
@RequiredArgsConstructor
public class NoticePhoneController {
    private final NoticePushService push;

    @PostMapping
    public Response<Boolean> add(@RequestBody Map<String, String> body) {
        return new Response<>(push.register(body.get("token"), LoggerUser.getUser().getUid(), body.get("lang")));
    }

    @PostMapping("/remove")
    public Response<Boolean> remove(@RequestBody Map<String, String> body) {
        push.unregister(body.get("token"), LoggerUser.getUser().getUid());
        return new Response<>(true);
    }
}
