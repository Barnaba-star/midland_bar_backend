package com.midland.bar.Hq;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * The one key MidlandHQ holds for this system. No user login opens /hq/**:
 * HQ calls server to server with the key in X-HQ-Key. With no key set
 * (HQ_API_KEY empty, or shorter than 32 characters) the whole door is shut.
 */
@Component
public class HqKey {

    /** The name of this system as HQ shows it. */
    public static final String SYSTEM = "BAR";
    public static final String SYSTEM_NAME = "BaronixTZ";

    private final byte[] key;

    public HqKey(@Value("${HQ_API_KEY:}") String key) {
        this.key = key == null || key.trim().length() < 32 ? null : key.trim().getBytes(StandardCharsets.UTF_8);
    }

    public void check(String given) {
        if (key == null)
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        if (given == null || !MessageDigest.isEqual(key, given.trim().getBytes(StandardCharsets.UTF_8)))
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Bad HQ key");
    }
}
