package com.midland.bar.Bar.Jicho;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.midland.bar.Config.Security.LoggerUser;
import com.midland.bar.Notification.Service.NotificationService;
import com.midland.bar.Setting.Model.Role;
import com.midland.bar.Uaa.Model.User;
import com.midland.bar.Uaa.Repository.UserRepository;
import com.midland.bar.Utils.Exceptions.BusinessException;
import lombok.RequiredArgsConstructor;
import lombok.extern.java.Log;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.util.*;

/**
 * Jicho in BaronixTZ (owner, 2026-12-30): the branch computer that watches the NVR cameras, the
 * same program as in Salonix. The base only: pairing, cameras, who is on the team, the night
 * guard, people counts and short videos. Judging tables against bills comes on top of this.
 */
@Service
@Log
@RequiredArgsConstructor
public class JichoService {

    static final Set<String> BOSSES = Set.of("ROOT", "DIRECTOR", "STAFF", "CEO", "MANAGER");
    /** Videos carry what people say: not for the main office, only for the branch's own bosses and root. */
    static final Set<String> VIDEO_BOSSES = Set.of("ROOT", "CEO", "MANAGER");
    /** Jicho asks every 15 seconds; after this long the moment is no longer in its memory. */
    static final int VIDEO_WAIT_SECONDS = 150;
    private static final String PAGE = "/pos/barReports";
    private static final ZoneId TZ = ZoneId.of("Africa/Dar_es_Salaam");
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final String KEY_CHARS = "abcdefghijkmnpqrstuvwxyz23456789";
    private static final DateTimeFormatter ISO_FLEX = new DateTimeFormatterBuilder()
            .appendPattern("yyyy-MM-dd'T'HH:mm:ss").optionalStart().appendPattern("[XXX][XX][X]").optionalEnd().toFormatter();

    private final JichoPairCodeRepository codes;
    private final JichoDeviceRepository devices;
    private final JichoCameraRepository cameras;
    private final JichoEventRepository events;
    private final StaffFaceRepository faces;
    private final StaffFaceConsentRepository consents;
    private final JichoLookService looks;
    private final JichoClipService clips;
    private final StaffFaceService staffFaces;
    private final StoredFileRepository files;
    private final NotificationService notificationService;
    private final UserRepository users;
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    // ================================================================= boss side (signed in)

    public void requireBoss() {
        if (!is(BOSSES)) throw new BusinessException("Jicho ni kwa CEO na Meneja tu");
    }

    public void requireVideoBoss() {
        if (!is(VIDEO_BOSSES)) throw new BusinessException("Video ni kwa CEO na Meneja wa branch tu");
    }

    private static boolean is(Set<String> allowed) {
        User user = LoggerUser.getUser();
        boolean ok = user != null && user.getRoles() != null
                && user.getRoles().stream().map(Role::getCode).anyMatch(allowed::contains);
        // Root is known by the token (isRoot -> authority ROOT), not always by a role row.
        var auth = org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication();
        if (!ok && auth != null)
            ok = auth.getAuthorities().stream().anyMatch(a -> allowed.contains(a.getAuthority()));
        return ok;
    }

    static String branch() {
        String b = LoggerUser.getBranchUID();
        if (b == null || b.isBlank()) throw new BusinessException("Chagua branch kwanza");
        return b;
    }

    @Transactional
    public Map<String, Object> newPairCode() {
        String b = branch();
        LocalDateTime now = LocalDateTime.now();
        String code;
        do {
            code = String.format("%06d", RANDOM.nextInt(1_000_000));
        } while (codes.existsByCodeAndUsedFalseAndExpiresAtAfter(code, now));
        JichoPairCode c = new JichoPairCode();
        c.setBranchUid(b);
        c.setCode(code);
        c.setExpiresAt(now.plusMinutes(10));
        c.setCreatedBy(LoggerUser.getEmail());
        codes.save(c);
        return Map.of("code", code, "expiresAt", c.getExpiresAt());
    }

    /** Everything the Jicho page shows: computers, cameras, today's figures, cases. */
    public Map<String, Object> status() {
        String b = branch();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("devices", devices.findByBranchUidAndActiveTrueOrderByCreatedAtAsc(b).stream().map(this::deviceView).toList());
        List<JichoCamera> cams = cameras.findByBranchUidAndActiveTrueOrderByCreatedAtAsc(b);
        Set<String> agreed = consents.findByBranchUid(b).stream().filter(x -> Boolean.TRUE.equals(x.getAgreed()))
                .map(StaffFaceConsent::getStaffUid).collect(java.util.stream.Collectors.toSet());
        out.put("cameras", cams.stream().map(c -> named(cameraView(c), agreed)).toList());
        long cases = events.countByBranchUidAndSuspiciousTrueAndCreatedAtAfter(b, LocalDate.now().atStartOfDay());
        Map<String, Object> today = new LinkedHashMap<>();
        today.put("cases", cases);
        today.put("busiest", busiest(b));
        out.put("today", today);
        out.put("cases", events.findTop100ByBranchUidAndSuspiciousTrueOrderByCreatedAtDesc(b).stream().limit(30).map(this::eventView).toList());
        out.put("staff", staffList(b));
        out.put("huduma", hudumaMenu(b));
        boolean sees = is(VIDEO_BOSSES);
        out.put("canVideo", sees);
        out.put("videos", sees ? clips.list(b) : List.of());
        return out;
    }

    /** Whoever took back their agreement has no name on a picture taken before that either. */
    @SuppressWarnings("unchecked")
    private Map<String, Object> named(Map<String, Object> camera, Set<String> agreed) {
        for (Map<String, Object> p : (List<Map<String, Object>>) camera.get("people")) {
            if (p.get("staffUid") != null && !agreed.contains(p.get("staffUid").toString())) {
                p.put("staffUid", null);
                p.put("how", null);
            }
        }
        return camera;
    }

    /** The most customers one camera saw together today, and when. Null = nothing counted yet. */
    private Map<String, Object> busiest(String b) {
        return jdbc.query("""
                SELECT (payload::jsonb ->> 'customersMax')::int n, created_at FROM bar_jicho_events
                WHERE branch_uid = ? AND type = 'watu.hesabu' AND created_at >= ? AND (payload::jsonb ->> 'customersMax') ~ '^[0-9]+$'
                ORDER BY 1 DESC, 2 LIMIT 1
                """, rs -> {
            if (!rs.next()) return null;
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("n", rs.getInt(1));
            m.put("at", rs.getTimestamp(2).toLocalDateTime());
            return m;
        }, b, Timestamp.valueOf(LocalDate.now().atStartOfDay()));
    }

    @Transactional
    public void removeDevice(String uid) {
        JichoDevice d = devices.findById(uid).filter(x -> branch().equals(x.getBranchUid()))
                .orElseThrow(() -> new BusinessException("Computer hiyo haipo"));
        d.setActive(false);
        devices.save(d);
    }

    @Transactional
    public Map<String, Object> saveCamera(Map<String, Object> body) {
        String b = branch();
        Object uid = body.get("uid");
        JichoCamera c = uid == null || uid.toString().isBlank() ? new JichoCamera()
                : cameras.findById(uid.toString()).filter(x -> b.equals(x.getBranchUid()) && Boolean.TRUE.equals(x.getActive()))
                .orElseThrow(() -> new BusinessException("Kamera hiyo haipo"));
        c.setBranchUid(b);
        if (body.get("name") != null) {
            String n = body.get("name").toString().trim();
            c.setName(n.isEmpty() ? "Kamera" : n.substring(0, Math.min(60, n.length())));
        }
        if (c.getName() == null) c.setName("Kamera");
        Integer ch = num(body.get("channel"));
        if (ch != null) {
            if (ch < 1 || ch > 64) throw new BusinessException("Namba ya kamera iwe 1 hadi 64");
            c.setChannel(ch);
        }
        Integer st = num(body.get("stream"));
        if (st != null) c.setStream(st == 2 ? 2 : 1);
        if (body.containsKey("modules")) {
            try {
                c.setModulesJson(json.writeValueAsString(cleanModules(body.get("modules"))));
            } catch (Exception e) {
                throw new BusinessException("Mipangilio ya kamera si sahihi");
            }
        }
        if (c.getModulesJson() == null) c.setModulesJson(json.createObjectNode().toString());
        return cameraView(cameras.save(c));
    }

    /** Every huduma Jicho offers (the tick list); add one in Jicho/huduma.py and here, and the page shows it. */
    private static final Set<String> HUDUMA = Set.of(
            "eneo", "watu", "ziara", "getini", "vyumba", "ulinzi", "mtu", "vitendo", "hesabu", "mnyama", "sauti", "video");

    /** The huduma menu this branch's Jicho last reported, for the page to show as ticks. */
    private List<?> hudumaMenu(String branch) {
        for (JichoDevice d : devices.findByBranchUidAndActiveTrueOrderByCreatedAtAsc(branch)) {
            if (d.getHudumaJson() != null && !d.getHudumaJson().isBlank()) {
                try {
                    List<?> menu = json.readValue(d.getHudumaJson(), new TypeReference<List<Map<String, Object>>>() { });
                    if (!menu.isEmpty()) return menu;
                } catch (Exception ignore) { /* a bad menu is simply not shown */ }
            }
        }
        return List.of();
    }

    /** Keep only the huduma Jicho knows; a ticked huduma carries its own settings (zones, hours...) as-is. */
    @SuppressWarnings("unchecked")
    private Map<String, Object> cleanModules(Object raw) {
        Map<String, Object> out = new LinkedHashMap<>();
        if (!(raw instanceof Map<?, ?> in)) return out;
        for (Map.Entry<?, ?> e : in.entrySet()) {
            String name = String.valueOf(e.getKey());
            if (!HUDUMA.contains(name)) continue;
            if (name.equals("video") && e.getValue() instanceof Map<?, ?> v) {
                out.put(name, Map.of("sound", Boolean.TRUE.equals(v.get("sound")), "cases", Boolean.TRUE.equals(v.get("cases"))));
            } else if (e.getValue() instanceof Map<?, ?> cfg) {
                out.put(name, new LinkedHashMap<>((Map<String, Object>) cfg));
            } else {
                out.put(name, new LinkedHashMap<>());       // ticked with no settings yet
            }
        }
        return out;
    }

    @Transactional
    public void removeCamera(String uid) {
        JichoCamera c = cameras.findById(uid).filter(x -> branch().equals(x.getBranchUid()))
                .orElseThrow(() -> new BusinessException("Kamera hiyo haipo"));
        c.setActive(false);
        cameras.save(c);
    }

    @Transactional
    public Map<String, Object> askSnapshot(String uid) {
        JichoCamera c = cameras.findById(uid).filter(x -> branch().equals(x.getBranchUid()))
                .orElseThrow(() -> new BusinessException("Kamera hiyo haipo"));
        c.setWantSnapshot(true);
        return cameraView(cameras.save(c));
    }

    public Optional<StoredFile> cameraSnapshot(String uid) {
        String b = branch();
        return cameras.findById(uid).filter(x -> b.equals(x.getBranchUid()) && x.getSnapshotFile() != null)
                .flatMap(c -> files.findById(c.getSnapshotFile()));
    }

    @Transactional
    public Map<String, Object> askVideo(String uid) {
        String b = branch();
        JichoCamera c = cameras.findById(uid).filter(x -> b.equals(x.getBranchUid()) && Boolean.TRUE.equals(x.getActive()))
                .orElseThrow(() -> new BusinessException("Kamera hiyo haipo"));
        if (!modules(c).containsKey("video")) throw new BusinessException("Washa video kwanza kwenye mipangilio ya kamera hii");
        if (clips.full(b)) throw new BusinessException("Video " + JichoClipService.MAX_A_DAY + " za leo zimetosha. Futa usizohitaji au subiri kesho");
        if (devices.findByBranchUidAndActiveTrueOrderByCreatedAtAsc(b).stream().noneMatch(JichoService::online))
            throw new BusinessException("Jicho imezimika kwenye computer ya branch. Iwashe kwanza");
        if (!videoAsked(c)) {
            c.setVideoAskedAt(LocalDateTime.now());
            c.setVideoAskedBy(LoggerUser.getEmail());
        }
        return cameraView(cameras.save(c));
    }

    public Optional<StoredFile> video(String uid) {
        return clips.file(branch(), uid);
    }

    public void removeVideo(String uid) {
        clips.remove(branch(), uid);
    }

    private static boolean videoAsked(JichoCamera c) {
        return c.getVideoAskedAt() != null && c.getVideoAskedAt().isAfter(LocalDateTime.now().minusSeconds(VIDEO_WAIT_SECONDS));
    }

    private static String videoRequest(JichoCamera c) {
        return "ask-" + c.getUid() + "-" + Timestamp.valueOf(c.getVideoAskedAt()).getTime();
    }

    private static boolean online(JichoDevice d) {
        return d.getLastSeenAt() != null && d.getLastSeenAt().isAfter(LocalDateTime.now().minusMinutes(3));
    }

    /** The boss touched person number {person} on the picture and said who it is. */
    @Transactional
    public Map<String, Object> who(String uid, Map<String, Object> body) {
        String b = branch();
        JichoCamera c = cameras.findById(uid).filter(x -> b.equals(x.getBranchUid()) && Boolean.TRUE.equals(x.getActive()))
                .orElseThrow(() -> new BusinessException("Kamera hiyo haipo"));
        // The same picture the boss was looking at, and of today: another one may show other people there.
        String seen = str(body.get("snapshot"));
        if (c.getSnapshotFile() == null || !c.getSnapshotFile().equals(seen))
            throw new BusinessException("Picha imebadilika. Angalia picha mpya kisha uguse tena");
        if (c.getSnapshotAt() == null || !c.getSnapshotAt().toLocalDate().equals(LocalDate.now()))
            throw new BusinessException("Picha hii si ya leo. Omba picha mpya kwanza");
        List<Map<String, Object>> people = peopleOf(c);
        Integer n = num(body.get("person"));
        if (n == null || n < 0 || n >= people.size()) throw new BusinessException("Mtu huyo hayupo kwenye picha");
        Map<String, Object> person = people.get(n);
        String key = c.getSnapshotFile() + "#" + n;
        String staffUid = str(body.get("staffUid"));
        String face = null;
        if ("sura".equals(person.get("how"))) person.put("seenAs", person.get("staffUid"));
        if (staffUid == null || staffUid.isBlank()) {
            looks.unsay(b, key);
            staffFaces.dropCameraFace(b, key);
            person.put("staffUid", null);
            person.put("how", null);
        } else {
            if (staffList(b).stream().noneMatch(s -> staffUid.equals(s.get("uid"))))
                throw new BusinessException("Mhudumu hapatikani");
            if (!consents.findByBranchUidAndStaffUid(b, staffUid).map(x -> Boolean.TRUE.equals(x.getAgreed())).orElse(false))
                throw new BusinessException("Kwanza weka kwamba mhudumu amekubali (Ripoti > Jicho > Nyuso za wahudumu)");
            StoredFile pic = files.findById(c.getSnapshotFile()).orElseThrow(() -> new BusinessException("Omba picha mpya kwanza"));
            double[] box = ((List<?>) person.get("box")).stream().mapToDouble(x -> ((Number) x).doubleValue()).toArray();
            looks.say(b, staffUid, c.getUid(), key, pic.getData(), box, LoggerUser.getEmail());
            person.put("staffUid", staffUid);
            person.put("how", "bosi");
            face = keepFace(b, staffUid, key, person, pic.getData());
        }
        c.setPeopleJson(write(people));
        Map<String, Object> out = cameraView(cameras.save(c));
        out.put("face", face);
        return out;
    }

    public Optional<StoredFile> eventImage(String uid) {
        String b = branch();
        return events.findById(uid).filter(x -> b.equals(x.getBranchUid()) && x.getImageFile() != null)
                .flatMap(e -> files.findById(e.getImageFile()));
    }

    public List<Map<String, Object>> eventList(LocalDate from, LocalDate to, boolean casesOnly) {
        String b = branch();
        LocalDate t = to == null ? LocalDate.now() : to;
        LocalDate f = from == null ? t : from;
        if (f.isBefore(t.minusDays(62))) f = t.minusDays(62);
        return events.findTop200ByBranchUidAndCreatedAtBetweenOrderByCreatedAtDesc(b, f.atStartOfDay(), t.plusDays(1).atStartOfDay())
                .stream().filter(e -> !casesOnly || Boolean.TRUE.equals(e.getSuspicious())).map(this::eventView).toList();
    }

    @Transactional
    public Map<String, Object> verdict(String uid, String verdict) {
        String v = verdict == null ? "" : verdict.trim().toUpperCase();
        if (!Set.of("KWELI", "SI_KWELI").contains(v)) throw new BusinessException("Chagua Kweli au Si kweli");
        JichoEvent e = events.findById(uid).filter(x -> branch().equals(x.getBranchUid()))
                .orElseThrow(() -> new BusinessException("Kesi hiyo haipo"));
        e.setVerdict(v);
        e.setVerdictBy(LoggerUser.getEmail());
        return eventView(events.save(e));
    }

    // ================================================================= Jicho side (/public/jicho, X-Jicho-Key)

    @Transactional
    public Map<String, Object> pair(Map<String, Object> body) {
        String code = body.get("code") == null ? "" : body.get("code").toString().replaceAll("\\D", "");
        JichoPairCode c = codes.findFirstByCodeAndUsedFalseAndExpiresAtAfter(code, LocalDateTime.now())
                .orElseThrow(() -> new BusinessException("Code si sahihi au imeisha muda. Tengeneza code mpya kwenye BaronixTZ."));
        c.setUsed(true);
        codes.save(c);
        JichoDevice d = new JichoDevice();
        d.setBranchUid(c.getBranchUid());
        d.setName(cut(str(body.get("machine")), 120));
        d.setOs(cut(str(body.get("os")), 160));
        d.setVersion(cut(str(body.get("version")), 20));
        if (body.get("huduma") instanceof List<?> menu) {
            try { d.setHudumaJson(json.writeValueAsString(menu)); } catch (Exception ignore) { /* keep pairing even if the menu is odd */ }
        }
        String key;
        do {
            key = "jk" + token(36);
        } while (devices.existsByDeviceKey(key));
        d.setDeviceKey(key);
        d.setLastSeenAt(LocalDateTime.now());
        devices.save(d);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("deviceKey", key);
        out.put("branchUid", c.getBranchUid());
        out.put("branchName", branchName(c.getBranchUid()));
        out.put("system", "baronix");
        return out;
    }

    public Optional<JichoDevice> device(String key) {
        return key == null || key.isBlank() ? Optional.empty() : devices.findByDeviceKeyAndActiveTrue(key);
    }

    /** What Jicho should do, with the branch's registered staff faces. */
    public Map<String, Object> config(JichoDevice d) {
        String b = d.getBranchUid();
        List<Map<String, Object>> staff = new ArrayList<>();
        Map<String, List<String>> photos = new LinkedHashMap<>();
        for (StaffFace f : faces.findByBranchUidOrderByCreatedAtAsc(b))
            photos.computeIfAbsent(f.getStaffUid(), k -> new ArrayList<>()).add("/public/jicho/staff/" + f.getUid());
        Map<String, List<Map<String, Object>>> worn = new LinkedHashMap<>();
        for (JichoLook l : looks.today(b))
            worn.computeIfAbsent(l.getStaffUid(), k -> new ArrayList<>()).add(Map.of(
                    "url", "/public/jicho/staff/look/" + l.getUid(), "camera", l.getCameraUid(),
                    "box", Arrays.stream(l.getBox().split(",")).map(Double::valueOf).toList()));
        for (Map<String, Object> s : staffList(b)) {
            String uid = (String) s.get("uid");
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("uid", uid);
            m.put("name", s.get("name"));
            m.put("photos", photos.getOrDefault(uid, List.of()));
            m.put("today", null);
            m.put("looks", worn.getOrDefault(uid, List.of()));
            staff.add(m);
        }
        List<Map<String, Object>> cams = new ArrayList<>();
        for (JichoCamera c : cameras.findByBranchUidAndActiveTrueOrderByCreatedAtAsc(b)) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", c.getUid());
            m.put("name", c.getName());
            m.put("channel", c.getChannel());
            m.put("stream", c.getStream());
            Map<String, Object> modules = modules(c);
            m.put("modules", modules);
            cams.add(m);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("branchName", branchName(b));
        out.put("system", "baronix");
        out.put("intervalSeconds", 60);
        out.put("staffVersion", Integer.toHexString((photos.toString() + looks.today(b).stream().map(JichoLook::getUid).toList()).hashCode()) + "-" + staff.size());
        out.put("staff", staff);
        out.put("cameras", cams);
        return out;
    }

    @Transactional
    public Map<String, Object> heartbeat(JichoDevice d, Map<String, Object> body) {
        d.setLastSeenAt(LocalDateTime.now());
        d.setOfflineTold(false);
        if (body.get("version") != null) d.setVersion(cut(body.get("version").toString(), 20));
        if (body.get("huduma") instanceof List<?> menu) {
            try { d.setHudumaJson(json.writeValueAsString(menu)); } catch (Exception ignore) { /* menu is only for the ticks */ }
        }
        try {
            d.setStatusJson(json.writeValueAsString(body.get("cameras")));
        } catch (Exception ignored) {
            // status is only for show
        }
        devices.save(d);
        List<JichoCamera> cams = cameras.findByBranchUidAndActiveTrueOrderByCreatedAtAsc(d.getBranchUid());
        List<Map<String, Object>> videos = cams.stream().filter(c -> videoAsked(c) && modules(c).containsKey("video"))
                .map(c -> Map.<String, Object>of("id", videoRequest(c), "cameraId", c.getUid(),
                        "secondsAgo", Duration.between(c.getVideoAskedAt(), LocalDateTime.now()).toMillis() / 1000.0)).toList();
        List<String> want = cams.stream()
                .filter(c -> Boolean.TRUE.equals(c.getWantSnapshot())).map(JichoCamera::getUid).toList();
        return Map.of("ok", true, "wantSnapshot", want, "wantVideo", videos);
    }

    /** A clip is kept only for a case of this branch or for the request that is waiting. */
    @Transactional
    public Map<String, Object> keepVideo(JichoDevice d, String metaJson, MultipartFile video) {
        Map<String, Object> meta = parse(metaJson);
        String b = d.getBranchUid();
        String cam = str(meta.get("cameraId"));
        JichoCamera c = cam == null ? null : cameras.findById(cam).filter(x -> b.equals(x.getBranchUid())).orElse(null);
        if (c == null) throw new BusinessException("Kamera haijulikani");
        if (!(modules(c).get("video") instanceof Map<?, ?> allowed)) throw new BusinessException("Video imezimwa kwenye kamera hii");
        boolean sound = Boolean.TRUE.equals(meta.get("sound"));
        if (sound && !Boolean.TRUE.equals(allowed.get("sound"))) throw new BusinessException("Sauti imezimwa kwenye kamera hii");
        JichoClip clip = new JichoClip();
        String eventId = str(meta.get("eventId"));
        if (eventId != null) {
            JichoEvent e = events.findByBranchUidAndEventId(b, eventId).filter(x -> Boolean.TRUE.equals(x.getSuspicious()))
                    .orElseThrow(() -> new BusinessException("Kesi hiyo haipo"));
            clip.setEventUid(e.getUid());
            clip.setSourceKey("case-" + e.getUid());
        } else {
            if (c.getVideoAskedAt() == null || !videoRequest(c).equals(str(meta.get("requestId"))))
                throw new BusinessException("Video hiyo haikuombwa");
            clip.setSourceKey(videoRequest(c));
            clip.setAskedBy(c.getVideoAskedBy());
            c.setVideoAskedAt(null);
            cameras.save(c);
        }
        clip.setBranchUid(b);
        clip.setCameraUid(c.getUid());
        clip.setCameraName(c.getName());
        clip.setTakenAt(time(meta.get("at")));
        clip.setSeconds(num(meta.get("seconds")));
        clip.setSound(sound);
        try {
            return Map.of("ok", true, "kept", clips.keep(clip, video.getBytes()));
        } catch (java.io.IOException e) {
            throw new BusinessException("Video haisomeki");
        }
    }

    private boolean wantsCaseVideo(JichoEvent e) {
        if (!Boolean.TRUE.equals(e.getSuspicious()) || e.getCameraUid() == null || clips.full(e.getBranchUid())) return false;
        return cameras.findById(e.getCameraUid()).filter(c -> e.getBranchUid().equals(c.getBranchUid()))
                .map(c -> modules(c).get("video") instanceof Map<?, ?> v && Boolean.TRUE.equals(v.get("cases"))).orElse(false);
    }

    @Transactional
    public Map<String, Object> snapshot(JichoDevice d, String metaJson, MultipartFile image) {
        Map<String, Object> meta = parse(metaJson);
        JichoCamera c = cameras.findById(str(meta.get("cameraId"))).filter(x -> d.getBranchUid().equals(x.getBranchUid()))
                .orElseThrow(() -> new BusinessException("Kamera haijulikani"));
        String old = c.getSnapshotFile();
        c.setSnapshotFile(store("jcs-", image));
        c.setSnapshotAt(LocalDateTime.now());
        c.setPeopleJson(people(meta.get("people")));
        c.setWantSnapshot(false);
        cameras.save(c);
        if (old != null && files.existsById(old)) files.deleteById(old);
        return Map.of("ok", true);
    }

    @Transactional
    public Map<String, Object> event(JichoDevice d, String metaJson, MultipartFile image) {
        Map<String, Object> meta = parse(metaJson);
        String eid = cut(str(meta.get("id")), 64);
        if (eid == null || eid.isBlank()) eid = UUID.randomUUID().toString();
        if (events.existsByEventId(eid)) return Map.of("ok", true, "repeat", true);
        String b = d.getBranchUid();
        JichoEvent e = new JichoEvent();
        e.setBranchUid(b);
        e.setDeviceUid(d.getUid());
        e.setEventId(eid);
        e.setModule(cut(str(meta.get("module")), 20));
        e.setType(cut(str(meta.get("type")), 40));
        e.setCameraUid(cut(str(meta.get("cameraId")), 255));
        e.setCameraName(cut(str(meta.get("cameraName")), 60));
        e.setZoneId(cut(str(meta.get("zoneId")), 40));
        e.setZoneName(cut(str(meta.get("zoneName")), 60));
        e.setStaffUid(cut(str(meta.get("staffUid")), 255));
        e.setStaffName(cut(str(meta.get("staffName")), 120));
        e.setStartedAt(time(meta.get("startedAt")));
        e.setEndedAt(time(meta.get("endedAt")));
        if (meta.get("minutes") instanceof Number n) e.setMinutes(n.doubleValue());
        try {
            e.setPayload(json.writeValueAsString(meta));
        } catch (Exception ignored) {
            // keep the event without its raw copy
        }
        d.setLastSeenAt(LocalDateTime.now());
        devices.save(d);

        // Only a case keeps its picture.
        boolean keepImage = "ulinzi.mtu".equals(e.getType());
        e.setSuspicious(keepImage);
        if (keepImage && image != null && !image.isEmpty()) e.setImageFile(store("jce-", image));
        events.save(e);
        if (Boolean.TRUE.equals(e.getSuspicious())) tellBosses(e);
        return Map.of("ok", true, "wantVideo", wantsCaseVideo(e));
    }

    private void tellBosses(JichoEvent e) {
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("zone", e.getZoneName() == null ? (e.getCameraName() == null ? "Kamera" : e.getCameraName()) : e.getZoneName());
        p.put("staff", e.getStaffName() == null ? "" : e.getStaffName());
        p.put("minutes", e.getMinutes() == null ? 0 : Math.round(e.getMinutes()));
        p.put("time", (e.getEndedAt() == null ? LocalDateTime.now() : e.getEndedAt()).toLocalTime().withSecond(0).withNano(0).toString());
        for (String u : bosses(e.getBranchUid())) {
            try {
                notificationService.notify(u, "NOTIFICATIONS.JICHO_NIGHT_TITLE", "NOTIFICATIONS.JICHO_NIGHT_MESSAGE", p, "visibility", PAGE);
            } catch (Exception ex) {
                log.warning("Jicho notify failed: " + ex.getMessage());
            }
        }
    }

    /** Every 5 minutes (07:00-23:00): a Jicho silent for 10 minutes is told once. */
    @Transactional
    public void checkSilent() {
        LocalDateTime limit = LocalDateTime.now().minusMinutes(10);
        for (JichoDevice d : devices.findByActiveTrue()) {
            if (d.getLastSeenAt() == null || d.getLastSeenAt().isAfter(limit) || Boolean.TRUE.equals(d.getOfflineTold())) continue;
            Map<String, Object> p = Map.of("name", d.getName() == null ? "Jicho" : d.getName(),
                    "time", d.getLastSeenAt().toLocalTime().withSecond(0).withNano(0).toString());
            for (String u : bosses(d.getBranchUid()))
                notificationService.notify(u, "NOTIFICATIONS.JICHO_OFFLINE_TITLE", "NOTIFICATIONS.JICHO_OFFLINE_MESSAGE", p, "visibility_off", PAGE);
            d.setOfflineTold(true);
            devices.save(d);
        }
    }

    public Optional<StoredFile> staffFace(JichoDevice d, String faceUid) {
        return faces.findById(faceUid).filter(f -> d.getBranchUid().equals(f.getBranchUid()))
                .flatMap(f -> files.findById(f.getFileName()));
    }

    public Optional<StoredFile> staffLook(JichoDevice d, String lookUid) {
        return looks.file(d.getBranchUid(), lookUid);
    }

    // ================================================================= helpers

    /** YES = registered from the camera, FULL = enough already, OTHER = it looks like somebody else, NO = not clear. */
    private String keepFace(String b, String staffUid, String key, Map<String, Object> person, byte[] picture) {
        staffFaces.dropCameraFace(b, key);
        if (!(person.get("face") instanceof List<?> f)) return "NO";
        Object seenAs = person.get("seenAs");
        if (seenAs != null && !seenAs.equals(staffUid)) return "OTHER";
        double[] box = f.stream().mapToDouble(x -> ((Number) x).doubleValue()).toArray();
        return staffFaces.addCameraFace(b, staffUid, key, JichoLookService.cut(picture, box)) ? "YES" : "FULL";
    }

    /** Four numbers of the picture (0..1) that make a box, else null. */
    private static List<Double> box(Object raw) {
        if (!(raw instanceof List<?> l) || l.size() != 4 || !l.stream().allMatch(x -> x instanceof Number)) return null;
        List<Double> xy = l.stream().map(JichoService::clamp).toList();
        return xy.get(2) <= xy.get(0) || xy.get(3) <= xy.get(1) ? null : xy;
    }

    /** What Jicho saw on a picture: only well-formed boxes, at most 30. */
    private String people(Object raw) {
        List<Map<String, Object>> out = new ArrayList<>();
        if (raw instanceof List<?> l) {
            for (Object o : l) {
                if (out.size() >= 30 || !(o instanceof Map<?, ?> p)) continue;
                List<Double> xy = box(p.get("box"));
                if (xy == null) continue;
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("box", xy);
                m.put("staffUid", cut(str(p.get("staffUid")), 255));
                m.put("how", cut(str(p.get("how")), 10));
                m.put("face", box(p.get("face")));
                out.add(m);
            }
        }
        return write(out);
    }

    private List<Map<String, Object>> peopleOf(JichoCamera c) {
        try {
            return c.getPeopleJson() == null ? new ArrayList<>()
                    : json.readValue(c.getPeopleJson(), new TypeReference<ArrayList<Map<String, Object>>>() {});
        } catch (Exception e) {
            return new ArrayList<>();
        }
    }

    private String write(Object o) {
        try {
            return json.writeValueAsString(o);
        } catch (Exception e) {
            throw new BusinessException("Taarifa ya Jicho haisomeki");
        }
    }

    private Map<String, Object> deviceView(JichoDevice d) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("uid", d.getUid());
        m.put("name", d.getName());
        m.put("version", d.getVersion());
        m.put("lastSeenAt", d.getLastSeenAt());
        m.put("online", online(d));
        try {
            m.put("cameras", d.getStatusJson() == null ? List.of() : json.readValue(d.getStatusJson(), new TypeReference<List<Object>>() {}));
        } catch (Exception e) {
            m.put("cameras", List.of());
        }
        return m;
    }

    private Map<String, Object> cameraView(JichoCamera c) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("uid", c.getUid());
        m.put("name", c.getName());
        m.put("channel", c.getChannel());
        m.put("stream", c.getStream());
        m.put("modules", modules(c));
        m.put("snapshotAt", c.getSnapshotAt());
        m.put("hasSnapshot", c.getSnapshotFile() != null);
        m.put("wantSnapshot", c.getWantSnapshot());
        m.put("snapshot", c.getSnapshotFile());
        m.put("people", peopleOf(c));
        m.put("videoAsked", videoAsked(c));
        return m;
    }

    private Map<String, Object> eventView(JichoEvent e) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("uid", e.getUid());
        m.put("type", e.getType());
        m.put("cameraName", e.getCameraName());
        m.put("zoneName", e.getZoneName());
        m.put("staffName", e.getStaffName());
        m.put("startedAt", e.getStartedAt());
        m.put("endedAt", e.getEndedAt());
        m.put("minutes", e.getMinutes());
        m.put("suspicious", e.getSuspicious());
        m.put("verdict", e.getVerdict());
        m.put("hasImage", e.getImageFile() != null);
        m.put("createdAt", e.getCreatedAt());
        return m;
    }

    private Map<String, Object> modules(JichoCamera c) {
        try {
            return c.getModulesJson() == null ? new LinkedHashMap<>() : json.readValue(c.getModulesJson(), new TypeReference<LinkedHashMap<String, Object>>() {});
        } catch (Exception e) {
            return new LinkedHashMap<>();
        }
    }

    private List<Map<String, Object>> staffList(String branchUid) {
        return jdbc.query("""
                SELECT s.uid, TRIM(COALESCE(s.first_name, '') || ' ' || COALESCE(s.last_name, '')) n,
                  (SELECT COUNT(*) FROM bar_staff_faces f WHERE f.staff_uid = s.uid AND f.branch_uid = s.branch_uid) faces,
                  EXISTS (SELECT 1 FROM bar_staff_face_consents k WHERE k.staff_uid = s.uid AND k.branch_uid = s.branch_uid AND k.agreed) agreed
                FROM bar_staffs s WHERE s.branch_uid = ? AND s.is_active = true AND COALESCE(s.referrer, false) = false ORDER BY s.first_name
                """, (rs, i) -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("uid", rs.getString("uid"));
            String n = rs.getString("n");
            m.put("name", n == null || n.isBlank() ? "Mhudumu" : n);
            m.put("faces", rs.getInt("faces"));
            m.put("agreed", rs.getBoolean("agreed"));
            return m;
        }, branchUid);
    }

    private String branchName(String branchUid) {
        try {
            return jdbc.queryForObject("SELECT branch_name FROM branches WHERE uid = ?", String.class, branchUid);
        } catch (Exception e) {
            return "Branch";
        }
    }

    /** CEO and managers of the branch, those given it as an extra branch too. */
    private List<String> bosses(String branchUid) {
        return users.findUidsInBranchWithRoles(branchUid, List.of("CEO", "MANAGER"));
    }

    private String store(String prefix, MultipartFile image) {
        try {
            if (image == null || image.isEmpty()) return null;
            if (image.getSize() > 5_000_000) throw new BusinessException("Picha ni kubwa mno");
            StoredFile sf = new StoredFile();
            sf.setName(prefix + UUID.randomUUID() + ".jpg");
            sf.setContentType("image/jpeg");
            sf.setData(image.getBytes());
            files.save(sf);
            return sf.getName();
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            log.warning("Jicho picture not stored: " + e.getMessage());
            return null;
        }
    }

    private Map<String, Object> parse(String metaJson) {
        try {
            return metaJson == null ? new HashMap<>() : json.readValue(metaJson, new TypeReference<HashMap<String, Object>>() {});
        } catch (Exception e) {
            throw new BusinessException("Taarifa ya Jicho haisomeki");
        }
    }

    static LocalDateTime time(Object o) {
        if (o == null || o.toString().isBlank()) return null;
        String s = o.toString().trim();
        try {
            return OffsetDateTime.parse(s, ISO_FLEX).atZoneSameInstant(TZ).toLocalDateTime();
        } catch (Exception e) {
            try {
                return LocalDateTime.parse(s.length() > 19 ? s.substring(0, 19) : s);
            } catch (Exception e2) {
                return null;
            }
        }
    }

    private static String token(int n) {
        StringBuilder b = new StringBuilder(n);
        for (int i = 0; i < n; i++) b.append(KEY_CHARS.charAt(RANDOM.nextInt(KEY_CHARS.length())));
        return b.toString();
    }

    private static String str(Object o) {
        return o == null ? null : o.toString();
    }

    private static String cut(String s, int n) {
        return s == null ? null : (s.length() > n ? s.substring(0, n) : s);
    }

    private static double clamp(Object o) {
        double v = o instanceof Number n ? n.doubleValue() : Double.parseDouble(o.toString());
        return Math.max(0, Math.min(1, Math.round(v * 10000) / 10000.0));
    }

    private static Integer num(Object o) {
        if (o == null || o.toString().isBlank()) return null;
        if (o instanceof Number n) return n.intValue();
        try {
            return Integer.parseInt(o.toString().trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
