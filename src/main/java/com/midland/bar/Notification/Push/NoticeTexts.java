package com.midland.bar.Notification.Push;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.InputStream;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What a notice's titleKey / messageKey say, in Swahili and English. The bell
 * translates them on the screen; a locked phone has no screen to do it, so the
 * server says the words. Same words as the website (notice-texts.json).
 */
final class NoticeTexts {
    private static final Pattern PARAM = Pattern.compile("\\{\\{\\s*(\\w+)\\s*}}");
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final JsonNode TEXTS = load();

    private NoticeTexts() {
    }

    private static JsonNode load() {
        try (InputStream in = NoticeTexts.class.getResourceAsStream("/notice-texts.json")) {
            return JSON.readTree(in);
        } catch (Exception e) {
            throw new IllegalStateException("notice-texts.json", e);
        }
    }

    /** The words, or null when the key has none (then nothing is pushed: never a raw key on a phone). */
    static String say(String key, String lang, String paramsJson) {
        if (key == null) return null;
        String name = key.startsWith("NOTIFICATIONS.") ? key.substring("NOTIFICATIONS.".length()) : key;
        String text = TEXTS.path("en".equals(lang) ? "en" : "sw").path(name).asText(null);
        if (text == null) return null;
        JsonNode params = null;
        try {
            if (paramsJson != null) params = JSON.readTree(paramsJson);
        } catch (Exception ignored) {
        }
        Matcher m = PARAM.matcher(text);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            JsonNode v = params == null ? null : params.get(m.group(1));
            m.appendReplacement(out, Matcher.quoteReplacement(value(m.group(1), v)));
        }
        return m.appendTail(out).toString();
    }

    private static String value(String name, JsonNode v) {
        if (v == null || v.isNull()) return "";
        if ("amount".equals(name)) {
            try {
                return String.format(java.util.Locale.US, "%,d", Math.round(Double.parseDouble(v.asText())));
            } catch (NumberFormatException ignored) {
            }
        }
        return v.asText();
    }
}
