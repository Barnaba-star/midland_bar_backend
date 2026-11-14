package com.midland.bar.Bar.StaffApp;

import com.midland.bar.Bar.Model.BarStaff;
import com.midland.bar.Bar.Model.SalesOpened;
import com.midland.bar.Bar.Model.StaffCommissions;
import com.midland.bar.Bar.Repository.BarStaffRepository;
import com.midland.bar.Bar.Repository.SalesOpenedRepository;
import com.midland.bar.Bar.Repository.StaffCommissionsRepository;
import com.midland.bar.Config.Security.LoggerUser;
import com.midland.bar.Setting.Repository.BranchRepository;
import com.midland.bar.Utils.Responses.Response;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Ellipse2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.SecureRandom;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.TimeUnit;

/**
 * A staff member's own app (owner, 2026-11-14). POS > Watumishi shows a QR
 * code for each one; scanned on their phone it opens their page - commission
 * earned, paid and owed, open bills - with no sign-in, and the phone can keep
 * it as an app under their own name and initials, apart from BaronixTZ.
 *
 * The QR carries a long random secret, not the staff code. Whoever holds it
 * can read that one person's page and nothing else (no selling, no other
 * staff); "Badilisha QR" makes a new one and the old stops working.
 */
@Slf4j
@RestController
@RequiredArgsConstructor
public class StaffAppController {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final String ALPHABET = "abcdefghijkmnpqrstuvwxyz23456789";

    private final BarStaffRepository barStaffRepository;
    private final StaffCommissionsRepository staffCommissionsRepository;
    private final SalesOpenedRepository salesOpenedRepository;
    private final BranchRepository branchRepository;

    @Value("${file.upload-dir}")
    private String uploadDir;

    /** The link for a staff member's QR; renew=true replaces the old one. */
    @PreAuthorize("@authChecker.hasPermissionOrRoot('SAVE_STAFF')")
    @PostMapping("/staffApp/link/{staffUid}")
    public Response<Map<String, Object>> link(@PathVariable String staffUid,
                                              @RequestParam(defaultValue = "false") boolean renew) {
        String branch = LoggerUser.getBranchUID();
        BarStaff staff = staffUid == null ? null : barStaffRepository.findBarStaffByUID(staffUid, branch)
                .filter(s -> Boolean.TRUE.equals(s.getIsActive())).orElse(null);
        if (staff == null)
            return new Response<>("Mhudumu hayupo");
        if (renew || staff.getAppToken() == null) {
            staff.setAppToken(newToken());
            barStaffRepository.save(staff);
            log.info("{} {} the own-app QR of staff {}", LoggerUser.getEmail(), renew ? "renewed" : "made", staff.getUid());
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("token", staff.getAppToken());
        m.put("path", "/m/" + staff.getAppToken());
        m.put("name", fullName(staff));
        m.put("initials", initials(staff));
        return new Response<>(m);
    }

    /** Their page: who they are, commission by day, what is owed, open bills. */
    @GetMapping("/public/staffApp/{token}")
    public ResponseEntity<Response<Map<String, Object>>> page(@PathVariable String token) {
        BarStaff staff = byToken(token);
        if (staff == null)
            return ResponseEntity.ok(new Response<>("QR hii haifanyi kazi tena - omba mpya kwa meneja"));
        String branch = staff.getBranchUid();
        LocalDate today = LocalDate.now();
        LocalDate monthStart = today.withDayOfMonth(1);

        Map<String, Object> m = new LinkedHashMap<>(who(staff));
        List<StaffCommissions> days = staffCommissionsRepository.findStaffDays(staff.getUid(), branch, today.minusDays(60), today);
        long todayEarned = 0, monthEarned = 0, monthPaid = 0, monthLoss = 0, monthBonus = 0, owed = 0;
        List<Map<String, Object>> rows = new ArrayList<>();
        for (StaffCommissions c : days) {
            int total = n(c.getTotalAmount()), paid = n(c.getPayedAmount()), left = n(c.getRemainingAmount());
            if (today.equals(c.getCreatedAt()))
                todayEarned += total;
            if (c.getCreatedAt() != null && !c.getCreatedAt().isBefore(monthStart)) {
                monthEarned += total;
                monthPaid += paid;
                monthLoss += n(c.getLossAmount());
                monthBonus += n(c.getBonusAmount());
            }
            if (left > 0)
                owed += left;
            if (rows.size() < 31) {
                Map<String, Object> r = new LinkedHashMap<>();
                r.put("date", c.getCreatedAt());
                r.put("earned", total);
                r.put("paid", paid);
                r.put("remaining", left);
                r.put("loss", n(c.getLossAmount()));
                r.put("bonus", n(c.getBonusAmount()));
                r.put("status", c.getPaymentStatus());
                rows.add(r);
            }
        }
        // Older days still owed count too.
        for (StaffCommissions c : staffCommissionsRepository.findOwedDays(staff.getUid(), branch, today.minusYears(2), today.minusDays(61)))
            owed += n(c.getRemainingAmount());

        m.put("today", todayEarned);
        m.put("month", Map.of("earned", monthEarned, "paid", monthPaid, "loss", monthLoss, "bonus", monthBonus));
        m.put("owed", owed);
        m.put("days", rows);

        List<Map<String, Object>> bills = new ArrayList<>();
        long billsTotal = 0;
        for (SalesOpened b : salesOpenedRepository.findOpenBillsByStaff(staff.getUid(), branch)) {
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("code", b.getSalesCode());
            r.put("amount", n(b.getBill()));
            r.put("paid", n(b.getPaidAmount()));
            billsTotal += n(b.getBill()) - n(b.getPaidAmount());
            bills.add(r);
        }
        m.put("openBills", bills);
        m.put("openBillsTotal", billsTotal);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new Response<>(m));
    }

    /** Name and initials only - what the website needs to write the phone's app manifest. */
    @GetMapping("/public/staffApp/{token}/who")
    public ResponseEntity<Response<Map<String, Object>>> whoIs(@PathVariable String token) {
        BarStaff staff = byToken(token);
        if (staff == null)
            return ResponseEntity.ok(new Response<>("QR hii haifanyi kazi tena"));
        return ResponseEntity.ok().cacheControl(CacheControl.noCache()).body(new Response<>(who(staff)));
    }

    /**
     * The icon the phone shows for their app: their photo when they have one,
     * else their initials on the Baronix amber - never the BaronixTZ logo, so
     * the two apps are not mixed up.
     */
    @GetMapping(value = "/public/staffApp/{token}/icon/{size}", produces = MediaType.IMAGE_PNG_VALUE)
    public ResponseEntity<byte[]> icon(@PathVariable String token, @PathVariable String size) {
        BarStaff staff = byToken(token);
        int px = size.startsWith("512") ? 512 : size.startsWith("96") ? 96 : 192;
        BufferedImage img = new BufferedImage(px, px, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g.setColor(new Color(0x2b2118));
            g.fillRect(0, 0, px, px);
            BufferedImage photo = staff == null ? null : photoOf(staff);
            if (photo != null) {
                // Centre square of the photo, filling the icon.
                int side = Math.min(photo.getWidth(), photo.getHeight());
                int x = (photo.getWidth() - side) / 2, y = (photo.getHeight() - side) / 2;
                g.drawImage(photo, 0, 0, px, px, x, y, x + side, y + side, null);
                // Their initials in a corner badge, so a photo of anyone still says whose app it is.
                int b = px * 38 / 100;
                g.setColor(new Color(0xF5A623));
                g.fill(new Ellipse2D.Double(px - b - px * 0.06, px - b - px * 0.06, b, b));
                drawCentred(g, initials(staff), new Color(0x1d1812), px - b - px * 0.06, px - b - px * 0.06, b, 0.42);
            } else {
                g.setColor(new Color(0xF5A623));
                double pad = px * 0.10;
                g.fill(new Ellipse2D.Double(pad, pad, px - 2 * pad, px - 2 * pad));
                drawCentred(g, staff == null ? "?" : initials(staff), new Color(0x1d1812), pad, pad, px - 2 * pad, 0.40);
            }
        } catch (Throwable e) {
            // No fonts on the server: a plain amber circle still beats the BaronixTZ logo.
            log.warn("Staff app icon drawn without text: {}", e.toString());
        } finally {
            g.dispose();
        }
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            ImageIO.write(img, "png", out);
            return ResponseEntity.ok().contentType(MediaType.IMAGE_PNG)
                    .cacheControl(CacheControl.maxAge(1, TimeUnit.HOURS)).body(out.toByteArray());
        } catch (Exception e) {
            return ResponseEntity.internalServerError().build();
        }
    }

    // ------------------------------------------------------------------ helpers

    private Map<String, Object> who(BarStaff staff) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("name", fullName(staff));
        m.put("firstName", staff.getFirstName());
        m.put("initials", initials(staff));
        m.put("shortName", shortName(staff));
        m.put("photo", staff.getPhoto() == null ? null : "/public/staffPhoto/" + staff.getPhoto());
        m.put("branchName", branchRepository.findById(staff.getBranchUid() == null ? "" : staff.getBranchUid())
                .map(b -> b.getBranchName()).orElse(null));
        return m;
    }

    private BarStaff byToken(String token) {
        if (token == null || token.length() < 20 || token.length() > 48)
            return null;
        return barStaffRepository.findByAppToken(token).orElse(null);
    }

    private BufferedImage photoOf(BarStaff staff) {
        if (staff.getPhoto() == null || staff.getPhoto().contains("/") || staff.getPhoto().contains(".."))
            return null;
        try {
            Path p = Paths.get(uploadDir).resolve(staff.getPhoto());
            return Files.exists(p) ? ImageIO.read(p.toFile()) : null;
        } catch (Exception e) {
            return null;
        }
    }

    private static void drawCentred(Graphics2D g, String text, Color color, double x, double y, double box, double scale) {
        g.setColor(color);
        Font font = new Font(Font.SANS_SERIF, Font.BOLD, (int) Math.round(box * scale));
        g.setFont(font);
        FontMetrics fm = g.getFontMetrics();
        int w = fm.stringWidth(text);
        float tx = (float) (x + (box - w) / 2);
        float ty = (float) (y + (box - fm.getHeight()) / 2 + fm.getAscent());
        g.drawString(text, tx, ty);
    }

    private static String newToken() {
        StringBuilder b = new StringBuilder(32);
        for (int i = 0; i < 32; i++)
            b.append(ALPHABET.charAt(RANDOM.nextInt(ALPHABET.length())));
        return b.toString();
    }

    static String fullName(BarStaff s) {
        StringBuilder b = new StringBuilder();
        for (String part : new String[]{s.getFirstName(), s.getLastName()})
            if (part != null && !part.isBlank())
                b.append(b.length() == 0 ? "" : " ").append(cap(part.trim()));
        return b.length() == 0 ? "Mhudumu" : b.toString();
    }

    /** "Juma Mussa" -> "JM". */
    static String initials(BarStaff s) {
        StringBuilder b = new StringBuilder();
        for (String part : new String[]{s.getFirstName(), s.getLastName()})
            if (part != null && !part.isBlank())
                b.append(Character.toUpperCase(part.trim().charAt(0)));
        return b.length() == 0 ? "M" : b.toString();
    }

    /** The label under the icon: "Juma M." - short enough for a home screen. */
    static String shortName(BarStaff s) {
        String first = s.getFirstName() == null || s.getFirstName().isBlank() ? "Mhudumu" : cap(s.getFirstName().trim());
        String last = s.getLastName() == null || s.getLastName().isBlank() ? "" : " " + Character.toUpperCase(s.getLastName().trim().charAt(0)) + ".";
        return first + last;
    }

    private static String cap(String w) {
        String l = w.toLowerCase();
        return l.isEmpty() ? l : Character.toUpperCase(l.charAt(0)) + l.substring(1);
    }

    private static int n(Integer v) {
        return v == null ? 0 : v;
    }
}
