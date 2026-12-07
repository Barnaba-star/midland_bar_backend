package com.midland.bar.Bar;

import com.midland.bar.Bar.AppRelease.AppReleaseController;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** One APK per phone kind (owner, 2026-12-07): each phone is given its own, the newest version. */
class AppReleaseTest {

    @TempDir Path dir;

    private Map<?, ?> latest(AppReleaseController c, String abi) {
        return (Map<?, ?>) c.latest(abi).getBody().get("data");
    }

    @Test
    void eachPhoneGetsItsOwnFileOfTheNewestVersion() throws Exception {
        File app = dir.resolve("app").toFile();
        assertTrue(app.mkdirs());
        for (String n : new String[]{"baronixtz-1.0.235.apk", "baronixtz-1.0.236-arm64.apk", "baronixtz-1.0.236-armv7.apk", "notes.txt"})
            Files.write(new File(app, n).toPath(), new byte[1000]);
        AppReleaseController c = new AppReleaseController();
        ReflectionTestUtils.setField(c, "uploadDir", dir.toString());

        assertEquals("1.0.236", latest(c, null).get("version"));
        assertEquals("/public/app/baronixtz-1.0.236-arm64.apk", latest(c, null).get("file"), "older apps (no abi): today's phones");
        assertEquals("/public/app/baronixtz-1.0.236-arm64.apk", latest(c, "arm64").get("file"));
        assertEquals("/public/app/baronixtz-1.0.236-armv7.apk", latest(c, "armv7").get("file"));
        assertEquals(2, ((Map<?, ?>) latest(c, null).get("files")).size());
        assertEquals(404, c.apk("notes.txt").getStatusCode().value());
        assertEquals(200, c.apk("baronixtz-1.0.236-armv7.apk").getStatusCode().value());
    }
}
