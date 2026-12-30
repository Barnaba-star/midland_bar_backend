package com.midland.bar.Notification.Push;

import com.google.auth.oauth2.GoogleCredentials;
import com.google.firebase.FirebaseApp;
import com.google.firebase.FirebaseOptions;
import com.google.firebase.messaging.*;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.io.ByteArrayInputStream;
import java.io.FileInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.stream.Collectors;

/**
 * Every notice of the bell also reaches the person's phone, locked or with the
 * app closed (owner, 2026-12-30). Android itself draws it: the message carries
 * its words, so nothing of the app has to be running. Credentials: env
 * FIREBASE_CREDENTIALS_JSON, or the file in notice.firebase-credentials; with
 * neither the bell works as before and nothing is pushed.
 */
@Slf4j
@Service
public class NoticePushService {
    /** The app makes these two channels (lib/push/notice_push.dart). */
    static final String IMPORTANT = "arifa_muhimu_v1", SALES = "arifa_mauzo_v1";
    private static final String NEW_SALE = "NOTIFICATIONS.NEW_SALE_TITLE";

    private final NoticePhoneRepository phones;
    private final ExecutorService sender = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "notice-push");
        t.setDaemon(true);
        return t;
    });
    private FirebaseMessaging fcm;

    public NoticePushService(NoticePhoneRepository phones,
                             @Value("${notice.firebase-credentials:firebase-service-account.json}") String credentialsPath) {
        this.phones = phones;
        try (InputStream in = credentials(credentialsPath)) {
            if (in == null) {
                log.warn("Firebase credentials not set: notices stay in the bell, phones are not told");
                return;
            }
            GoogleCredentials key = GoogleCredentials.fromStream(in);
            FirebaseApp app = FirebaseApp.getApps().stream().filter(a -> a.getName().equals("notices")).findFirst()
                    .orElseGet(() -> FirebaseApp.initializeApp(FirebaseOptions.builder().setCredentials(key).build(), "notices"));
            fcm = FirebaseMessaging.getInstance(app);
            log.info("Firebase ready - notices reach locked phones");
        } catch (Exception e) {
            log.error("Firebase init failed - notices stay in the bell", e);
        }
    }

    private static InputStream credentials(String path) throws Exception {
        String inline = System.getenv("FIREBASE_CREDENTIALS_JSON");
        if (inline != null && !inline.isBlank()) return new ByteArrayInputStream(inline.getBytes(StandardCharsets.UTF_8));
        return path != null && !path.isBlank() && Files.exists(Path.of(path)) ? new FileInputStream(path) : null;
    }

    /** This phone now shows [userUid]'s notices, and nobody else's. */
    public boolean register(String token, String userUid, String lang) {
        if (token == null || token.isBlank() || token.length() > 512 || userUid == null) return false;
        NoticePhone p = phones.findById(token).orElseGet(NoticePhone::new);
        p.setToken(token);
        p.setUserUid(userUid);
        p.setLang("en".equals(lang) ? "en" : "sw");
        p.setUpdatedAt(LocalDateTime.now());
        phones.save(p);
        return true;
    }

    public void unregister(String token, String userUid) {
        if (token != null) phones.forgetOwn(token, userUid);
    }

    /**
     * Tells these users' phones. Sent after the caller's transaction commits,
     * on a thread of its own: a sale or a camera never waits, and never fails,
     * because of a phone.
     */
    public void tell(Collection<String> userUids, String titleKey, String messageKey, String paramsJson, String route) {
        if (fcm == null || userUids == null) return;
        List<String> uids = userUids.stream().filter(java.util.Objects::nonNull).distinct().toList();
        if (uids.isEmpty()) return;
        Runnable job = () -> sender.submit(() -> send(uids, titleKey, messageKey, paramsJson, route));
        if (TransactionSynchronizationManager.isSynchronizationActive())
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    job.run();
                }
            });
        else
            job.run();
    }

    private void send(List<String> uids, String titleKey, String messageKey, String paramsJson, String route) {
        try {
            Map<String, List<String>> byLang = phones.findToTell(uids).stream().collect(Collectors.groupingBy(
                    p -> "en".equals(p.getLang()) ? "en" : "sw", Collectors.mapping(NoticePhone::getToken, Collectors.toList())));
            List<String> dead = new ArrayList<>();
            for (var e : byLang.entrySet()) {
                String title = NoticeTexts.say(titleKey, e.getKey(), paramsJson), body = NoticeTexts.say(messageKey, e.getKey(), paramsJson);
                if (title == null || body == null) {
                    log.warn("Notice {} has no words in notice-texts.json: not pushed", titleKey);
                    return;
                }
                // Firebase takes 500 phones in one message.
                for (int i = 0; i < e.getValue().size(); i += 500) {
                    List<String> tokens = e.getValue().subList(i, Math.min(i + 500, e.getValue().size()));
                    BatchResponse res = fcm.sendEachForMulticast(message(tokens, NEW_SALE.equals(titleKey), title, body, route));
                    for (int k = 0; k < res.getResponses().size(); k++) {
                        SendResponse r = res.getResponses().get(k);
                        if (r.isSuccessful() || r.getException() == null) continue;
                        // Only a token Firebase says is gone: a refused message must not drop good phones.
                        if (r.getException().getMessagingErrorCode() == MessagingErrorCode.UNREGISTERED) dead.add(tokens.get(k));
                        log.warn("Notice push failed for a phone: {}", r.getException().getMessage());
                    }
                    log.info("Notice {} to {} phone(s), {} delivered", titleKey, tokens.size(), res.getSuccessCount());
                }
            }
            if (!dead.isEmpty()) phones.forget(dead);
        } catch (Exception e) {
            log.warn("Notice push failed: {}", e.getMessage());
        }
    }

    /**
     * A sale is news, not an alarm: silent, and the newest takes the place of the
     * one before it, or a busy shop would fill the owner's screen.
     */
    static MulticastMessage message(List<String> tokens, boolean sale, String title, String body, String route) {
        AndroidNotification.Builder shown = AndroidNotification.builder().setChannelId(sale ? SALES : IMPORTANT);
        if (sale) shown.setTag("mauzo");
        else shown.setDefaultSound(true);
        return MulticastMessage.builder()
                .addAllTokens(tokens)
                .setNotification(Notification.builder().setTitle(title).setBody(body).build())
                .setAndroidConfig(AndroidConfig.builder()
                        .setPriority(sale ? AndroidConfig.Priority.NORMAL : AndroidConfig.Priority.HIGH)
                        .setTtl((sale ? 2L : 24L) * 60 * 60 * 1000)
                        .setNotification(shown.build())
                        .build())
                .putData("kind", sale ? "NOTICE_SALE" : "NOTICE")
                .putData("route", route == null ? "" : route)
                .build();
    }
}
