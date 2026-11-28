package com.midland.bar.Bar.Burudani.Quiz;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.URLDecoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Questions from Open Trivia DB (opentdb.com) - free, no key, English,
 * multiple choice. Asked once when a game is made, then kept with the game.
 */
@Service
public class OpenTriviaService {
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build();
    private final ObjectMapper json = new ObjectMapper();

    public record Q(String text, List<String> options, int correct, String category, String difficulty) {}

    /** [category] = Open Trivia DB id or null for any; [difficulty] = easy | medium | hard | null. */
    public List<Q> fetch(int amount, Integer category, String difficulty) throws Exception {
        StringBuilder url = new StringBuilder("https://opentdb.com/api.php?type=multiple&encode=url3986&amount=").append(amount);
        if (category != null) url.append("&category=").append(category);
        if (difficulty != null) url.append("&difficulty=").append(difficulty);
        HttpResponse<String> res = http.send(HttpRequest.newBuilder(URI.create(url.toString()))
                .timeout(Duration.ofSeconds(15)).GET().build(), HttpResponse.BodyHandlers.ofString());
        if (res.statusCode() == 429)
            throw new IllegalStateException("Huduma ya maswali inaomba usubiri sekunde chache, jaribu tena");
        if (res.statusCode() >= 400)
            throw new IllegalStateException("Huduma ya maswali haikujibu (" + res.statusCode() + ")");
        JsonNode root = json.readTree(res.body());
        int code = root.path("response_code").asInt(-1);
        if (code == 1)
            throw new IllegalStateException("Hakuna maswali ya kutosha kwenye kundi hili - punguza idadi au badili kundi");
        if (code == 5)
            throw new IllegalStateException("Huduma ya maswali inaomba usubiri sekunde chache, jaribu tena");
        if (code != 0)
            throw new IllegalStateException("Huduma ya maswali imekataa ombi (" + code + ")");
        List<Q> out = new ArrayList<>();
        for (JsonNode r : root.path("results")) {
            String right = dec(r.path("correct_answer").asText());
            List<String> options = new ArrayList<>();
            options.add(right);
            for (JsonNode w : r.path("incorrect_answers")) options.add(dec(w.asText()));
            Collections.shuffle(options);
            out.add(new Q(dec(r.path("question").asText()), options, options.indexOf(right),
                    dec(r.path("category").asText()), dec(r.path("difficulty").asText())));
        }
        return out;
    }

    private static String dec(String s) {
        return URLDecoder.decode(s.replace("+", "%2B"), StandardCharsets.UTF_8).trim();
    }
}
