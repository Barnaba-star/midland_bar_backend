package com.midland.bar.Bar.Burudani.Quiz;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;

/**
 * English -> Kiswahili for Chemsha Bongo (owner, 2026-11-28) with MyMemory
 * (api.mymemory.translated.net) - free, no key, a daily limit. The owner can
 * still edit each question before the game starts.
 */
@Slf4j
@Service
public class MyMemoryTranslator {
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build();
    private final ObjectMapper json = new ObjectMapper();
    private final Map<String, String> cache = new ConcurrentHashMap<>();
    private final ExecutorService pool = Executors.newFixedThreadPool(6, r -> {
        Thread t = new Thread(r, "translate");
        t.setDaemon(true);
        return t;
    });

    /** Each text in Kiswahili, in the same order; null when the service refused (out of free words today). */
    public List<String> toSwahili(List<String> texts) {
        List<Future<String>> jobs = new ArrayList<>();
        for (String t : texts) jobs.add(pool.submit(() -> one(t)));
        List<String> out = new ArrayList<>();
        try {
            for (Future<String> f : jobs) {
                String s = f.get(40, TimeUnit.SECONDS);
                if (s == null) return null;
                out.add(s);
            }
        } catch (Exception e) {
            log.warn("Translation failed: {}", e.getMessage());
            return null;
        }
        return out;
    }

    private String one(String text) throws Exception {
        if (text == null || text.isBlank()) return text;
        // Plain numbers and years need no translation.
        if (text.matches("[0-9 .,:%/+-]+")) return text;
        String hit = cache.get(text);
        if (hit != null) return hit;
        String q = text.length() > 480 ? text.substring(0, 480) : text;
        String url = "https://api.mymemory.translated.net/get?langpair=en%7Csw&q=" + URLEncoder.encode(q, StandardCharsets.UTF_8);
        HttpResponse<String> res = http.send(HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(20)).GET().build(),
                HttpResponse.BodyHandlers.ofString());
        if (res.statusCode() >= 400) return null;
        JsonNode root = json.readTree(res.body());
        String out = root.path("responseData").path("translatedText").asText("");
        int status = root.path("responseStatus").asInt(200);
        if (status != 200 || out.isBlank() || out.toUpperCase().startsWith("MYMEMORY WARNING") || out.toUpperCase().contains("QUERY LENGTH LIMIT"))
            return null;
        out = out.trim();
        cache.put(text, out);
        return out;
    }
}
