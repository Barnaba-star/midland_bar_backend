package com.midland.bar.Bar.Jicho;

import com.midland.bar.Config.Security.LoggerUser;
import com.midland.bar.Bar.Model.BarStaff;
import com.midland.bar.Uaa.Model.User;
import com.midland.bar.Utils.Exceptions.BusinessException;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.time.LocalDateTime;
import java.util.*;

/**
 * Usajili wa nyuso za wahudumu (owner, 2026-11-19): the team's faces, so the
 * camera counts customers only. The CEO/manager records each person's
 * consent, then takes 3-5 pictures. The pictures go to the camera's face
 * library (or our own matcher) - they are never shown on a public page.
 */
@Service
@RequiredArgsConstructor
public class StaffFaceService {

    static final int MAX_FACES = 5;
    /** On top of the phone pictures: faces as the branch camera itself sees them. */
    static final int MAX_CAMERA_FACES = 3;
    static final int GOOD_FACES = 3;
    private static final Set<String> TYPES = Set.of("image/jpeg", "image/png", "image/webp");
    private static final long MAX_BYTES = 8L * 1024 * 1024;

    private final StaffFaceRepository faces;
    private final StaffFaceConsentRepository consents;
    private final StoredFileRepository files;
    private final EntityManager em;
    private final JichoLookService jichoLooks;

    private static String branch() {
        String b = LoggerUser.getBranchUID();
        if (b == null || b.isBlank())
            throw new BusinessException("Chagua branch kwanza");
        return b;
    }

    private static String who() {
        User u = LoggerUser.getUser();
        return u == null ? null : u.getUsername();
    }

    /** Every active team member with their consent and pictures. */
    public Map<String, Object> list() {
        String b = branch();
        Map<String, List<StaffFace>> byStaff = new HashMap<>();
        for (StaffFace f : faces.findByBranchUidOrderByCreatedAtAsc(b))
            byStaff.computeIfAbsent(f.getStaffUid(), k -> new ArrayList<>()).add(f);
        Map<String, StaffFaceConsent> byConsent = new HashMap<>();
        for (StaffFaceConsent c : consents.findByBranchUid(b))
            byConsent.put(c.getStaffUid(), c);

        List<Map<String, Object>> rows = new ArrayList<>();
        int ready = 0;
        for (BarStaff s : staffList(b)) {
            List<StaffFace> mine = byStaff.getOrDefault(s.getUid(), List.of());
            StaffFaceConsent c = byConsent.get(s.getUid());
            boolean agreed = c != null && Boolean.TRUE.equals(c.getAgreed());
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("staffUid", s.getUid());
            m.put("name", name(s));
            m.put("category", s.getBarCategory());
            m.put("phone", s.getPhoneNumber());
            m.put("agreed", agreed);
            m.put("agreedAt", agreed ? c.getAgreedAt() : null);
            m.put("agreedBy", agreed ? c.getAgreedBy() : null);
            m.put("faces", mine.stream().map(StaffFaceService::faceView).toList());
            m.put("ready", agreed && mine.size() >= GOOD_FACES);
            if (agreed && mine.size() >= GOOD_FACES) ready++;
            rows.add(m);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("staff", rows);
        out.put("ready", ready);
        out.put("total", rows.size());
        out.put("maxFaces", MAX_FACES);
        out.put("goodFaces", GOOD_FACES);
        return out;
    }

    private static Map<String, Object> faceView(StaffFace f) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("uid", f.getUid());
        m.put("at", f.getCreatedAt());
        m.put("camera", f.getSourceKey() != null);
        return m;
    }

    /** The person said yes (or no). No = every picture of them is deleted. */
    @Transactional
    public Map<String, Object> consent(String staffUid, boolean agreed) {
        String b = branch();
        BarStaff s = staffOf(b, staffUid);
        StaffFaceConsent c = consents.findByBranchUidAndStaffUid(b, s.getUid()).orElseGet(() -> {
            StaffFaceConsent n = new StaffFaceConsent();
            n.setBranchUid(b);
            n.setStaffUid(s.getUid());
            return n;
        });
        if (agreed) {
            c.setAgreed(true);
            c.setAgreedAt(LocalDateTime.now());
            c.setAgreedBy(who());
            c.setWithdrawnAt(null);
        } else {
            c.setAgreed(false);
            c.setWithdrawnAt(LocalDateTime.now());
            eraseAll(b, s.getUid());
            jichoLooks.eraseStaff(b, s.getUid());
        }
        consents.save(c);
        return list();
    }

    @Transactional
    public Map<String, Object> addFace(String staffUid, MultipartFile file) {
        String b = branch();
        BarStaff s = staffOf(b, staffUid);
        boolean agreed = consents.findByBranchUidAndStaffUid(b, s.getUid())
                .map(c -> Boolean.TRUE.equals(c.getAgreed())).orElse(false);
        if (!agreed)
            throw new BusinessException("Kwanza weka kwamba mhudumu amekubali nyuso zake zisajiliwe");
        if (faces.countByBranchUidAndStaffUidAndSourceKeyIsNull(b, s.getUid()) >= MAX_FACES)
            throw new BusinessException("Picha " + MAX_FACES + " zinatosha. Ondoa moja kwanza");
        if (file == null || file.isEmpty())
            throw new BusinessException("Chagua picha");
        if (file.getSize() > MAX_BYTES)
            throw new BusinessException("Picha ni kubwa mno (zaidi ya MB 8)");
        String type = file.getContentType();
        if (type == null || !TYPES.contains(type))
            throw new BusinessException("Picha iwe JPG, PNG au WEBP");
        String ext = type.equals("image/png") ? ".png" : type.equals("image/webp") ? ".webp" : ".jpg";
        String name = "sxf-" + UUID.randomUUID() + ext;
        StoredFile sf = new StoredFile();
        sf.setName(name);
        sf.setContentType(type);
        try {
            sf.setData(file.getBytes());
        } catch (IOException e) {
            throw new BusinessException("Picha haikuhifadhika, jaribu tena");
        }
        files.save(sf);
        StaffFace f = new StaffFace();
        f.setBranchUid(b);
        f.setStaffUid(s.getUid());
        f.setFileName(name);
        f.setCreatedBy(who());
        faces.save(f);
        return list();
    }

    /**
     * A boss said who this person on the camera picture is, and the face is clear: keep it, so the camera
     * compares with a face it took itself. The caller has checked consent. False = there are enough already.
     */
    @Transactional
    public boolean addCameraFace(String branchUid, String staffUid, String sourceKey, byte[] jpeg) {
        dropCameraFace(branchUid, sourceKey);
        if (faces.countByBranchUidAndStaffUidAndSourceKeyIsNotNull(branchUid, staffUid) >= MAX_CAMERA_FACES) return false;
        StoredFile sf = new StoredFile();
        sf.setName("sxf-" + UUID.randomUUID() + ".jpg");
        sf.setContentType("image/jpeg");
        sf.setData(jpeg);
        files.save(sf);
        StaffFace f = new StaffFace();
        f.setBranchUid(branchUid);
        f.setStaffUid(staffUid);
        f.setFileName(sf.getName());
        f.setSourceKey(sourceKey);
        f.setCreatedBy(who());
        faces.save(f);
        return true;
    }

    /** The boss changed their mind about this person: the face taken from them goes. */
    @Transactional
    public void dropCameraFace(String branchUid, String sourceKey) {
        faces.findByBranchUidAndSourceKey(branchUid, sourceKey).forEach(this::erase);
    }

    @Transactional
    public Map<String, Object> removeFace(String faceUid) {
        String b = branch();
        StaffFace f = faces.findById(faceUid).filter(x -> b.equals(x.getBranchUid()))
                .orElseThrow(() -> new BusinessException("Picha haipatikani"));
        erase(f);
        return list();
    }

    /** The picture itself - only this branch's bosses (checked by the controller). */
    public Optional<StoredFile> faceFile(String faceUid) {
        String b = branch();
        return faces.findById(faceUid).filter(x -> b.equals(x.getBranchUid()))
                .flatMap(f -> files.findById(f.getFileName()));
    }

    private void eraseAll(String branch, String staffUid) {
        faces.findByBranchUidAndStaffUidOrderByCreatedAtAsc(branch, staffUid).forEach(this::erase);
    }

    /** For good: the bytes too, not just hidden. */
    private void erase(StaffFace f) {
        if (files.existsById(f.getFileName()))
            files.deleteById(f.getFileName());
        faces.delete(f);
    }

    private BarStaff staffOf(String branch, String uid) {
        if (uid == null || uid.isBlank())
            throw new BusinessException("Mhudumu hapatikani");
        return em.createQuery("SELECT s FROM BarStaff s WHERE s.uid = :u AND s.branchUid = :b AND s.isActive = true AND COALESCE(s.referrer, false) = false", BarStaff.class)
                .setParameter("u", uid).setParameter("b", branch).getResultStream().findFirst()
                .orElseThrow(() -> new BusinessException("Mhudumu hapatikani"));
    }

    private List<BarStaff> staffList(String branch) {
        return em.createQuery("SELECT s FROM BarStaff s WHERE s.branchUid = :b AND s.isActive = true AND COALESCE(s.referrer, false) = false ORDER BY s.firstName", BarStaff.class)
                .setParameter("b", branch).getResultList();
    }

    static String name(BarStaff s) {
        String n = ((s.getFirstName() == null ? "" : s.getFirstName()) + " " + (s.getLastName() == null ? "" : s.getLastName())).trim();
        return n.isEmpty() ? "Mhudumu" : n;
    }
}
