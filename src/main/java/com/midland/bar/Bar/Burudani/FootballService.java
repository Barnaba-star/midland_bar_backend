package com.midland.bar.Bar.Burudani;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Football for Burudani TV from API-Football (api-sports.io) with the bar's
 * own key. One request brings every game of the day; it is kept and asked
 * again every [liveSeconds] while a game is being played, every
 * [idleSeconds] otherwise - however many TVs are watching - so a free plan
 * (about 100 requests a day) lasts.
 */
@Slf4j
@Service
public class FootballService {
    static final String BASE = "https://v3.football.api-sports.io";
    static final Set<String> LIVE = Set.of("1H", "HT", "2H", "ET", "BT", "P", "LIVE", "INT", "SUSP");
    static final Set<String> DONE = Set.of("FT", "AET", "PEN");

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build();
    private final ObjectMapper json = new ObjectMapper();
    private final Map<String, Day> days = new ConcurrentHashMap<>();
    private final Map<String, Found> leagueSearches = new ConcurrentHashMap<>();

    @Value("${bar.football.live-seconds:120}")
    private long liveSeconds;
    @Value("${bar.football.idle-seconds:1800}")
    private long idleSeconds;

    record Day(LocalDate date, LocalDateTime at, List<Map<String, Object>> games, String error, boolean live) {}
    record Found(LocalDateTime at, List<Map<String, Object>> leagues, String error) {}
    public record Games(List<Map<String, Object>> games, String error) {}

    /** Today's games (Dar es Salaam time), all leagues - the caller keeps the ones it shows. */
    public Games today(String key) {
        LocalDate today = LocalDate.now();
        Day d = days.get(key);
        if (fresh(d, today))
            return new Games(d.games(), d.error());
        synchronized (key.intern()) {
            d = days.get(key);
            if (fresh(d, today))
                return new Games(d.games(), d.error());
            Day next = fetchDay(key, today, d);
            days.put(key, next);
            return new Games(next.games(), next.error());
        }
    }

    private boolean fresh(Day d, LocalDate today) {
        if (d == null || !d.date().equals(today)) return false;
        long wait = d.live() ? liveSeconds : idleSeconds;
        // A failed call is tried again sooner, but not every second.
        if (d.error() != null) wait = Math.min(wait, 300);
        return d.at().plusSeconds(wait).isAfter(LocalDateTime.now());
    }

    private Day fetchDay(String key, LocalDate date, Day old) {
        try {
            JsonNode root = get(key, "/fixtures?date=" + date + "&timezone=Africa/Dar_es_Salaam");
            String error = errorOf(root);
            if (error != null) {
                log.warn("Burudani football: {}", error);
                // Keep what was shown before rather than an empty screen.
                return new Day(date, LocalDateTime.now(), old != null && old.date().equals(date) ? old.games() : List.of(), error, false);
            }
            List<Map<String, Object>> games = new ArrayList<>();
            boolean live = false;
            for (JsonNode r : root.path("response")) {
                Map<String, Object> g = new LinkedHashMap<>();
                String status = r.path("fixture").path("status").path("short").asText("");
                g.put("id", r.path("fixture").path("id").asLong());
                g.put("kickoff", r.path("fixture").path("date").asText(""));
                g.put("status", status);
                g.put("state", LIVE.contains(status) ? "LIVE" : DONE.contains(status) ? "DONE" : "NS".equals(status) || "TBD".equals(status) ? "NEXT" : "OFF");
                g.put("minute", r.path("fixture").path("status").path("elapsed").isNumber() ? r.path("fixture").path("status").path("elapsed").asInt() : null);
                g.put("leagueId", r.path("league").path("id").asInt());
                g.put("league", r.path("league").path("name").asText(""));
                g.put("country", r.path("league").path("country").asText(""));
                g.put("leagueLogo", r.path("league").path("logo").asText(""));
                g.put("home", r.path("teams").path("home").path("name").asText(""));
                g.put("homeLogo", r.path("teams").path("home").path("logo").asText(""));
                g.put("away", r.path("teams").path("away").path("name").asText(""));
                g.put("awayLogo", r.path("teams").path("away").path("logo").asText(""));
                g.put("homeGoals", r.path("goals").path("home").isNumber() ? r.path("goals").path("home").asInt() : null);
                g.put("awayGoals", r.path("goals").path("away").isNumber() ? r.path("goals").path("away").asInt() : null);
                if (LIVE.contains(status)) live = true;
                games.add(g);
            }
            return new Day(date, LocalDateTime.now(), games, null, live);
        } catch (Exception e) {
            log.warn("Burudani football failed: {}", e.getMessage());
            return new Day(date, LocalDateTime.now(), old != null && old.date().equals(date) ? old.games() : List.of(),
                    "Haikufikia huduma ya mpira", false);
        }
    }

    /** Leagues by name or country, for picking what the TV shows (kept a day). */
    public Found leagues(String key, String q) {
        String query = q == null ? "" : q.trim();
        String cacheKey = key + "|" + query.toLowerCase();
        Found f = leagueSearches.get(cacheKey);
        if (f != null && f.at().plusHours(24).isAfter(LocalDateTime.now()) && f.error() == null)
            return f;
        try {
            String enc = URLEncoder.encode(query, StandardCharsets.UTF_8);
            // A country name (Tanzania, England...) lists that country's leagues; anything else searches names.
            JsonNode root = get(key, "/leagues?current=true&search=" + enc);
            String error = errorOf(root);
            List<Map<String, Object>> out = new ArrayList<>();
            if (error == null)
                for (JsonNode r : root.path("response")) {
                    Map<String, Object> l = new LinkedHashMap<>();
                    l.put("id", r.path("league").path("id").asInt());
                    l.put("name", r.path("league").path("name").asText(""));
                    l.put("type", r.path("league").path("type").asText(""));
                    l.put("logo", r.path("league").path("logo").asText(""));
                    l.put("country", r.path("country").path("name").asText(""));
                    out.add(l);
                }
            f = new Found(LocalDateTime.now(), out, error);
        } catch (Exception e) {
            f = new Found(LocalDateTime.now(), List.of(), "Haikufikia huduma ya mpira");
        }
        leagueSearches.put(cacheKey, f);
        return f;
    }

    /** A key was changed: forget what the old one brought. */
    public void forget(String key) {
        if (key == null) return;
        days.remove(key);
        leagueSearches.keySet().removeIf(k -> k.startsWith(key + "|"));
    }

    private JsonNode get(String key, String path) throws Exception {
        HttpRequest req = HttpRequest.newBuilder(URI.create(BASE + path))
                .timeout(Duration.ofSeconds(15))
                .header("x-apisports-key", key)
                .GET().build();
        HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString());
        if (res.statusCode() >= 400)
            throw new IllegalStateException("HTTP " + res.statusCode());
        return json.readTree(res.body());
    }

    /** API-Football puts problems in "errors" (an object or a list) with HTTP 200. */
    private static String errorOf(JsonNode root) {
        JsonNode errs = root.path("errors");
        if ((errs.isObject() || errs.isArray()) && errs.size() > 0) {
            String text = errs.toString();
            if (text.contains("token") || text.contains("key")) return "API key si sahihi au imeisha muda";
            if (text.contains("requests") || text.contains("limit")) return "Maombi ya leo yamekwisha kwenye mpango wako wa API";
            return "Huduma ya mpira: " + (text.length() > 160 ? text.substring(0, 160) : text);
        }
        return null;
    }
}
