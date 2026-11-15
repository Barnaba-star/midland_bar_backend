package com.midland.bar.Bar.Push;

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
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Rings the waiter's phone through Firebase Cloud Messaging (owner, 2026-11-15):
 * a customer ordered / called from their bill's QR. Data-only, high priority,
 * so the app puts up its own full-screen alarm even with the screen off or the
 * app closed. Credentials: env FIREBASE_CREDENTIALS_JSON (the service account
 * JSON itself) or the file in bar.firebase-credentials; with neither, pushes
 * are skipped and the app's polling still alerts.
 */
@Slf4j
@Service
public class PushService {
    private final PushTokenRepository repository;
    private final ExecutorService sender = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "waiter-push");
        t.setDaemon(true);
        return t;
    });
    private FirebaseMessaging fcm;

    public PushService(PushTokenRepository repository,
                       @Value("${bar.firebase-credentials:firebase-service-account.json}") String credentialsPath) {
        this.repository = repository;
        try (InputStream in = credentials(credentialsPath)) {
            if (in == null) {
                log.warn("Firebase credentials not set: waiter push alarms are off");
                return;
            }
            FirebaseApp app = FirebaseApp.getApps().stream().filter(a -> a.getName().equals("waiters")).findFirst()
                    .orElseGet(() -> {
                        try {
                            return FirebaseApp.initializeApp(FirebaseOptions.builder()
                                    .setCredentials(GoogleCredentials.fromStream(in)).build(), "waiters");
                        } catch (Exception e) {
                            throw new IllegalStateException(e);
                        }
                    });
            fcm = FirebaseMessaging.getInstance(app);
            log.info("Firebase ready - waiter push alarms on");
        } catch (Exception e) {
            log.error("Firebase init failed - waiter push alarms off", e);
        }
    }

    private static InputStream credentials(String path) throws Exception {
        String inline = System.getenv("FIREBASE_CREDENTIALS_JSON");
        if (inline != null && !inline.isBlank()) return new ByteArrayInputStream(inline.getBytes(StandardCharsets.UTF_8));
        return path != null && Files.exists(Path.of(path)) ? new FileInputStream(path) : null;
    }

    public boolean ready() {
        return fcm != null;
    }

    /** This phone now rings for [staffUid] in [branchUid]. */
    public void register(String token, String branchUid, String staffUid, String email) {
        PushToken p = repository.findById(token).orElseGet(PushToken::new);
        p.setToken(token);
        p.setBranchUid(branchUid);
        p.setStaffUid(staffUid);
        p.setUserEmail(email);
        p.setUpdatedAt(LocalDateTime.now());
        repository.save(p);
    }

    public void unregister(String token) {
        repository.deleteById(token);
    }

    /**
     * Rings [staffUid]'s phones in the branch, or every registered waiter's
     * phone there when no one is named. Sent after the caller's transaction
     * commits, on a thread of its own: the customer's request never waits.
     * [key] = 'c<callUid>' / 'o<orderUid>' (the app rings once per key);
     * [billUid] lets the waiter's phone show the nickname it gave the bill.
     */
    public void ring(String branchUid, String staffUid, String billUid, String key, String body) {
        if (fcm == null || branchUid == null) return;
        Runnable job = () -> sender.submit(() -> send(branchUid, staffUid, billUid, key, body));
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

    private void send(String branchUid, String staffUid, String billUid, String key, String body) {
        try {
            List<PushToken> rows = staffUid == null || staffUid.isBlank()
                    ? repository.findByBranchUid(branchUid)
                    : repository.findByBranchUidAndStaffUid(branchUid, staffUid);
            if (rows.isEmpty()) return;
            List<String> tokens = rows.stream().map(PushToken::getToken).toList();
            MulticastMessage msg = MulticastMessage.builder()
                    .addAllTokens(tokens)
                    .setAndroidConfig(AndroidConfig.builder()
                            .setPriority(AndroidConfig.Priority.HIGH)
                            .setTtl(5 * 60 * 1000L)
                            .build())
                    .putData("kind", "WAITER_ALARM")
                    .putData("key", key == null ? "" : key)
                    .putData("billUid", billUid == null ? "" : billUid)
                    .putData("staffUid", staffUid == null ? "" : staffUid)
                    .putData("title", "MTEJA ANAKUHITAJI!")
                    .putData("body", body == null ? "" : body)
                    .build();
            BatchResponse res = fcm.sendEachForMulticast(msg);
            List<String> dead = new ArrayList<>();
            for (int i = 0; i < res.getResponses().size(); i++) {
                SendResponse r = res.getResponses().get(i);
                if (!r.isSuccessful() && r.getException() != null) {
                    MessagingErrorCode code = r.getException().getMessagingErrorCode();
                    if (code == MessagingErrorCode.UNREGISTERED || code == MessagingErrorCode.INVALID_ARGUMENT)
                        dead.add(tokens.get(i));
                    log.warn("Waiter push failed for a phone: {}", r.getException().getMessage());
                }
            }
            if (!dead.isEmpty()) repository.deleteTokens(dead);
            log.info("Waiter push '{}' to {} phone(s), {} delivered", key, tokens.size(), res.getSuccessCount());
        } catch (Exception e) {
            log.warn("Waiter push failed: {}", e.getMessage());
        }
    }
}
