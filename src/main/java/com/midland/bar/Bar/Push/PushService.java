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
        p.setPurpose(null);
        p.setUpdatedAt(LocalDateTime.now());
        repository.save(p);
    }

    public static final String APPROVER = "APPROVER";

    /** The CEO's phone: rings when a payout waits for their approval. */
    public void registerApprover(String token, String branchUid, String userUid, String email) {
        PushToken p = repository.findById(token).orElseGet(PushToken::new);
        p.setToken(token);
        p.setBranchUid(branchUid);
        p.setStaffUid(userUid);
        p.setUserEmail(email);
        p.setPurpose(APPROVER);
        p.setUpdatedAt(LocalDateTime.now());
        repository.save(p);
    }

    /** Every CEO phone of the branch: a payout is waiting (owner, 2026-12-07). */
    public void ringApprovers(String branchUid, String key, String title, String body) {
        if (fcm == null || branchUid == null) return;
        Runnable job = () -> sender.submit(() -> {
            List<PushToken> rows = repository.findByBranchUid(branchUid).stream()
                    .filter(t -> APPROVER.equals(t.getPurpose())).toList();
            deliver(rows, "SPEND_APPROVAL", key, null, null, title, body);
        });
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

    /**
     * The waiter's own phone: a thank-you was confirmed for them (Asante,
     * owner 2026-12-15) - a plain notice, not the customer alarm.
     */
    public void thank(String branchUid, String staffUid, String billUid, String key, String body) {
        if (fcm == null || branchUid == null || staffUid == null) return;
        Runnable job = () -> sender.submit(() -> {
            try {
                List<PushToken> rows = repository.findByBranchUidAndStaffUid(branchUid, staffUid)
                        .stream().filter(t -> t.getPurpose() == null).toList();
                deliver(rows, "ASANTE", key, billUid, staffUid, "UMEPOKEA ASANTE 🙏", body);
            } catch (Exception e) {
                log.warn("Asante push failed: {}", e.getMessage());
            }
        });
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
            // The CEO's phone is not a waiter's: it rings only for payouts.
            List<PushToken> rows = (staffUid == null || staffUid.isBlank()
                    ? repository.findByBranchUid(branchUid)
                    : repository.findByBranchUidAndStaffUid(branchUid, staffUid))
                    .stream().filter(t -> t.getPurpose() == null).toList();
            deliver(rows, "WAITER_ALARM", key, billUid, staffUid, "MTEJA ANAKUHITAJI!", body);
        } catch (Exception e) {
            log.warn("Waiter push failed: {}", e.getMessage());
        }
    }

    private void deliver(List<PushToken> rows, String kind, String key, String billUid, String staffUid, String title, String body) {
        try {
            if (rows.isEmpty()) return;
            List<String> tokens = rows.stream().map(PushToken::getToken).toList();
            MulticastMessage msg = MulticastMessage.builder()
                    .addAllTokens(tokens)
                    .setAndroidConfig(AndroidConfig.builder()
                            .setPriority(AndroidConfig.Priority.HIGH)
                            .setTtl(5 * 60 * 1000L)
                            .build())
                    .putData("kind", kind)
                    .putData("key", key == null ? "" : key)
                    .putData("billUid", billUid == null ? "" : billUid)
                    .putData("staffUid", staffUid == null ? "" : staffUid)
                    .putData("title", title)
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
            log.info("Push {} '{}' to {} phone(s), {} delivered", kind, key, tokens.size(), res.getSuccessCount());
        } catch (Exception e) {
            log.warn("Waiter push failed: {}", e.getMessage());
        }
    }
}
