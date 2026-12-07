package com.midland.bar.Bar.AppRelease;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.io.File;
import java.time.Duration;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The Android app, served from the backend's volume (UPLOAD_DIR/app/) rather
 * than from inside the website (owner, 2026-11-13): a 62 MB APK in the
 * website made every website deploy a 62 MB upload, and a weak line kept
 * cutting it. A new release is one file dropped into the volume - the
 * download page asks /public/app/latest which one is newest.
 */
@RestController
public class AppReleaseController {

    /**
     * baronixtz-1.0.236.apk (all phones, as before), or one per phone kind
     * (owner, 2026-12-07, a light app): -arm64 for today's phones, -armv7 for
     * old 32-bit ones - about a third of the size each.
     */
    private static final Pattern NAME = Pattern.compile("^baronixtz-(\\d+)\\.(\\d+)\\.(\\d+)(?:-(arm64|armv7))?\\.apk$");
    private static final MediaType APK = MediaType.parseMediaType("application/vnd.android.package-archive");

    @Value("${file.upload-dir}")
    private String uploadDir;

    private File dir() {
        return new File(uploadDir, "app");
    }

    /**
     * {version, file, mb} of the newest APK for this phone, or empty data when
     * none. abi: "armv7" for an old 32-bit phone; anything else (or none - the
     * apps before 1.0.236 send none) gets today's phones' file. "files" lists
     * each kind of the newest version, for the download page.
     */
    @GetMapping("/public/app/latest")
    public ResponseEntity<Map<String, Object>> latest(@org.springframework.web.bind.annotation.RequestParam(required = false) String abi) {
        File[] files = dir().listFiles((d, n) -> NAME.matcher(n).matches());
        Map<String, Object> out = new LinkedHashMap<>();
        if (files != null && files.length > 0) {
            long top = Arrays.stream(files).mapToLong(AppReleaseController::rank).max().getAsLong();
            Map<String, File> kinds = new LinkedHashMap<>();
            for (File f : files) {
                if (rank(f) != top) continue;
                Matcher m = NAME.matcher(f.getName());
                m.matches();
                kinds.put(m.group(4) == null ? "all" : m.group(4), f);
            }
            String want = "armv7".equalsIgnoreCase(abi) ? "armv7" : "arm64";
            File pick = kinds.getOrDefault(want, kinds.getOrDefault("all", kinds.values().iterator().next()));
            Matcher m = NAME.matcher(pick.getName());
            m.matches();
            out.put("version", m.group(1) + "." + m.group(2) + "." + m.group(3));
            out.put("file", "/public/app/" + pick.getName());
            out.put("mb", mb(pick));
            Map<String, Object> each = new LinkedHashMap<>();
            kinds.forEach((k, f) -> each.put(k, Map.of("file", "/public/app/" + f.getName(), "mb", mb(f))));
            out.put("files", each);
        }
        return ResponseEntity.ok().cacheControl(CacheControl.noCache()).body(Map.of("data", out));
    }

    private static double mb(File f) {
        return Math.round(f.length() / 100000.0) / 10.0;
    }

    /** Old links and "just give me the app": straight to the newest file. */
    @GetMapping("/public/app/latest/download")
    public ResponseEntity<Void> latestDownload(@org.springframework.web.bind.annotation.RequestParam(required = false) String abi) {
        Object file = ((Map<?, ?>) latest(abi).getBody().get("data")).get("file");
        if (file == null) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.status(302).header(HttpHeaders.LOCATION, file.toString()).build();
    }

    @GetMapping("/public/app/{name}")
    public ResponseEntity<Resource> apk(@PathVariable String name) {
        if (!NAME.matcher(name).matches()) {
            return ResponseEntity.notFound().build();
        }
        File f = new File(dir(), name);
        if (!f.isFile()) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok()
                .contentType(APK)
                .contentLength(f.length())
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + name + "\"")
                // A version's file never changes; a new release is a new name.
                .cacheControl(CacheControl.maxAge(Duration.ofDays(30)).cachePublic())
                .body(new FileSystemResource(f));
    }

    private static long rank(File f) {
        Matcher m = NAME.matcher(f.getName());
        if (!m.matches()) return -1;
        return Long.parseLong(m.group(1)) * 1_000_000L + Long.parseLong(m.group(2)) * 1_000L + Long.parseLong(m.group(3));
    }
}
