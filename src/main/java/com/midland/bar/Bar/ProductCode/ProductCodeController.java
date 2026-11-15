package com.midland.bar.Bar.ProductCode;

import com.midland.bar.Bar.Model.BarServiceEntity;
import com.midland.bar.Bar.Repository.BarServiceRepository;
import com.midland.bar.Config.Security.LoggerUser;
import com.midland.bar.Utils.Responses.Response;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.security.SecureRandom;
import java.util.*;

/**
 * Stickers and teach-by-photo (owner, 2026-11-15).
 *
 * 1. A product with no barcode of its own (mishkaki, a juice made here, a
 *    bottle without a label) gets one made by the system: an EAN-13 starting
 *    "29" - the range kept for codes used inside one shop, so it never clashes
 *    with a factory barcode. It is saved as the product's barcode, printed as
 *    a sticker, and every scan after finds it like any other barcode.
 *
 * 2. Teach-by-photo: the phone reads the words on a label (and its colours)
 *    and keeps them on the product. A later photo is compared with them to
 *    SUGGEST the product - the person still taps the right one, since two
 *    look-alike bottles can be mixed up.
 */
@Slf4j
@RestController
@RequestMapping("/productCode")
@RequiredArgsConstructor
public class ProductCodeController {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final int MAX_WORDS = 60;

    private final BarServiceRepository barServiceRepository;

    /**
     * Sticker rows for these products. One without a barcode gets a new one;
     * one that has a barcode keeps it (a reprint), so the sticker always
     * carries what the scan will look for.
     */
    @PreAuthorize("@authChecker.hasPermissionOrRoot('SAVE_SERVICE') or @authChecker.hasPermissionOrRoot('SAVE_STORE')")
    @PostMapping("/stickers")
    @Transactional
    public Response<List<Map<String, Object>>> stickers(@RequestBody Map<String, List<String>> body) {
        String branch = LoggerUser.getBranchUID();
        List<String> uids = body == null || body.get("uids") == null ? List.of() : body.get("uids");
        if (uids.isEmpty())
            return new Response<>("Chagua bidhaa kwanza");
        if (uids.size() > 300)
            return new Response<>("Bidhaa nyingi mno kwa mara moja (300 tu)");
        List<Map<String, Object>> out = new ArrayList<>();
        int made = 0;
        for (String uid : new LinkedHashSet<>(uids)) {
            BarServiceEntity s = barServiceRepository.findForUpdate(uid, branch).orElse(null);
            if (s == null || !Boolean.TRUE.equals(s.getIsActive())) continue;
            if (blank(s.getBarcode())) {
                s.setBarcode(newCode(branch));
                barServiceRepository.save(s);
                made++;
            }
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("uid", s.getUid());
            m.put("name", s.getServiceName());
            m.put("barcode", s.getBarcode());
            m.put("price", s.getPrice());
            m.put("unit", s.getUnit());
            out.add(m);
        }
        if (made > 0)
            log.info("{} made {} sticker barcode(s) in branch {}", LoggerUser.getEmail(), made, branch);
        return new Response<>(out);
    }

    /** What the phone needs to match a photo: each taught product's words and colours. */
    @PreAuthorize("isAuthenticated()")
    @GetMapping("/photoIndex")
    public Response<List<Map<String, Object>>> photoIndex() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (BarServiceEntity s : barServiceRepository.findPhotoTaught(LoggerUser.getBranchUID())) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("uid", s.getUid());
            m.put("words", s.getPhotoWords());
            m.put("color", s.getPhotoColor());
            out.add(m);
        }
        return new Response<>(out);
    }

    /**
     * Teach one product from a photo: its words are added to the ones it
     * already has (a few photos from different sides read better than one),
     * its colours replace the old ones.
     */
    @PreAuthorize("@authChecker.hasPermissionOrRoot('SAVE_SERVICE') or @authChecker.hasPermissionOrRoot('SAVE_STORE')")
    @PostMapping("/photo/{uid}")
    @Transactional
    public Response<Map<String, Object>> teach(@PathVariable String uid, @RequestBody Map<String, Object> body) {
        BarServiceEntity s = barServiceRepository.findForUpdate(uid, LoggerUser.getBranchUID()).orElse(null);
        if (s == null || !Boolean.TRUE.equals(s.getIsActive()))
            return new Response<>("Bidhaa haipo");
        Set<String> words = new LinkedHashSet<>(split(s.getPhotoWords()));
        Object w = body == null ? null : body.get("words");
        if (w instanceof Collection<?> c)
            for (Object o : c) words.addAll(split(String.valueOf(o)));
        else if (w != null)
            words.addAll(split(String.valueOf(w)));
        if (words.isEmpty())
            return new Response<>("Picha haikusomeka - piga tena karibu na lebo, kwenye mwanga");
        List<String> keep = new ArrayList<>(words);
        if (keep.size() > MAX_WORDS) keep = keep.subList(keep.size() - MAX_WORDS, keep.size());
        String joined = String.join(" ", keep);
        while (joined.length() > 1000) {
            keep = keep.subList(1, keep.size());
            joined = String.join(" ", keep);
        }
        s.setPhotoWords(joined);
        Object color = body.get("color");
        if (color != null && String.valueOf(color).matches("[0-9,]{1,200}"))
            s.setPhotoColor(String.valueOf(color));
        barServiceRepository.save(s);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("uid", s.getUid());
        m.put("words", s.getPhotoWords());
        m.put("count", keep.size());
        return new Response<>(m);
    }

    /** Forget what was taught - a wrong photo, start again. */
    @PreAuthorize("@authChecker.hasPermissionOrRoot('SAVE_SERVICE') or @authChecker.hasPermissionOrRoot('SAVE_STORE')")
    @PostMapping("/photo/{uid}/forget")
    @Transactional
    public Response<Boolean> forget(@PathVariable String uid) {
        BarServiceEntity s = barServiceRepository.findForUpdate(uid, LoggerUser.getBranchUID()).orElse(null);
        if (s == null)
            return new Response<>("Bidhaa haipo");
        s.setPhotoWords(null);
        s.setPhotoColor(null);
        barServiceRepository.save(s);
        return new Response<>(true);
    }

    /** Lower-case words of 2+ letters/digits, at most 30 long. */
    static List<String> split(String text) {
        if (text == null) return List.of();
        List<String> out = new ArrayList<>();
        for (String t : text.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+")) {
            if (t.length() >= 2 && t.length() <= 30) out.add(t);
        }
        return out;
    }

    /** A new in-shop EAN-13 ("29" + 10 random digits + check digit) no product in the branch carries. */
    private String newCode(String branch) {
        for (int tries = 0; tries < 20; tries++) {
            StringBuilder b = new StringBuilder("29");
            for (int i = 0; i < 10; i++) b.append(RANDOM.nextInt(10));
            String code = b.append(checkDigit(b.toString())).toString();
            if (barServiceRepository.findByBarcode(branch, code).isEmpty()) return code;
        }
        throw new IllegalStateException("Could not make a free barcode");
    }

    /** EAN-13 check digit of the first 12 digits. */
    static int checkDigit(String twelve) {
        int sum = 0;
        for (int i = 0; i < 12; i++) {
            int d = twelve.charAt(i) - '0';
            sum += (i % 2 == 0) ? d : d * 3;
        }
        return (10 - sum % 10) % 10;
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }
}
