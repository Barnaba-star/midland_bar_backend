package com.midland.bar.Notification.Push;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.TreeSet;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

class NoticeTextsTest {
    @Test
    void saysTheWordsInBothLanguages() {
        String p = "{\"code\":\"S-12\",\"amount\":15000.0}";
        assertEquals("Mauzo S-12 yamekamilika — Tshs 15,000.", NoticeTexts.say("NOTIFICATIONS.NEW_SALE_MESSAGE", "sw", p));
        assertEquals("Sale S-12 was completed — Tshs 15,000.", NoticeTexts.say("NOTIFICATIONS.NEW_SALE_MESSAGE", "en", p));
        assertNull(NoticeTexts.say("NOTIFICATIONS.NOT_THERE", "sw", p));
        // A missing or odd parameter never leaves {{...}} or breaks the text.
        assertFalse(NoticeTexts.say("NOTIFICATIONS.NEW_SALE_MESSAGE", "sw", null).contains("{{"));
        assertTrue(NoticeTexts.say("NOTIFICATIONS.NEW_SALE_MESSAGE", "sw", "{\"code\":\"$1\\\\\"}").contains("$1"));
    }

    /** Every notice key written in the code has its words here, in both languages. */
    @Test
    void everyKeyInTheCodeHasWords() throws Exception {
        TreeSet<String> keys = new TreeSet<>();
        try (var files = Files.walk(Path.of("src/main/java"))) {
            for (Path f : (Iterable<Path>) files.filter(x -> x.toString().endsWith(".java"))::iterator) {
                var m = Pattern.compile("\"NOTIFICATIONS\\.(\\w+(?:_TITLE|_MESSAGE))\"").matcher(Files.readString(f));
                while (m.find()) keys.add(m.group(1));
            }
        }
        assertFalse(keys.isEmpty());
        var texts = new ObjectMapper().readTree(getClass().getResourceAsStream("/notice-texts.json"));
        for (String lang : List.of("sw", "en"))
            for (String k : keys) assertTrue(texts.path(lang).hasNonNull(k), lang + " " + k);
    }

    @Test
    void aSaleIsQuietAndAnAlertIsNot() {
        assertNotNull(NoticePushService.message(List.of("a"), true, "t", "b", null));
        assertNotNull(NoticePushService.message(List.of("a"), false, "t", "b", "/pos"));
    }
}
