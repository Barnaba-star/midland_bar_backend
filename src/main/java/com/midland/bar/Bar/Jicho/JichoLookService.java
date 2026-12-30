package com.midland.bar.Bar.Jicho;

import com.midland.bar.Utils.Exceptions.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Today's clothes of the staff, as the bosses pointed them out on the camera picture. */
@Service
@RequiredArgsConstructor
public class JichoLookService {

    static final int MAX_A_DAY = 12;
    private static final ZoneId TZ = ZoneId.of("Africa/Dar_es_Salaam");

    private final JichoLookRepository looks;
    private final StoredFileRepository files;

    static LocalDate today() {
        return LocalDate.now(TZ);
    }

    public List<JichoLook> today(String branchUid) {
        return looks.findByBranchUidAndDayOrderByUidAsc(branchUid, today());
    }

    @Transactional
    public void say(String branchUid, String staffUid, String cameraUid, String sourceKey, byte[] picture, double[] box, String by) {
        looks.findByBranchUidAndSourceKey(branchUid, sourceKey).forEach(this::erase);
        if (today(branchUid).stream().filter(l -> staffUid.equals(l.getStaffUid())).count() >= MAX_A_DAY)
            throw new BusinessException("Mhudumu huyu ameonyeshwa mara " + MAX_A_DAY + " leo, zinatosha");
        StoredFile sf = new StoredFile();
        sf.setName("jct-" + UUID.randomUUID() + ".jpg");
        sf.setContentType("image/jpeg");
        sf.setData(cut(picture, box));
        files.save(sf);
        JichoLook l = new JichoLook();
        l.setBranchUid(branchUid);
        l.setStaffUid(staffUid);
        l.setDay(today());
        l.setFileName(sf.getName());
        l.setCameraUid(cameraUid);
        l.setBox(java.util.Arrays.stream(box).mapToObj(String::valueOf).collect(java.util.stream.Collectors.joining(",")));
        l.setSourceKey(sourceKey);
        l.setSaidBy(by);
        looks.save(l);
    }

    /** "Si mhudumu": takes back what was said about this person on this picture. */
    @Transactional
    public void unsay(String branchUid, String sourceKey) {
        looks.findByBranchUidAndSourceKey(branchUid, sourceKey).forEach(this::erase);
    }

    /** Consent withdrawn: nothing of this person stays. */
    @Transactional
    public void eraseStaff(String branchUid, String staffUid) {
        looks.findByBranchUidAndStaffUid(branchUid, staffUid).forEach(this::erase);
    }

    public Optional<StoredFile> file(String branchUid, String uid) {
        return looks.findById(uid).filter(l -> branchUid.equals(l.getBranchUid()) && today().equals(l.getDay()))
                .flatMap(l -> files.findById(l.getFileName()));
    }

    /** Clothes change every day: yesterday's pictures are deleted for good. */
    @Scheduled(cron = "0 10 0,6 * * *", zone = "Africa/Dar_es_Salaam")
    @Transactional
    public void forgetOldDays() {
        looks.findByDayBefore(today()).forEach(this::erase);
    }

    private void erase(JichoLook l) {
        if (files.existsById(l.getFileName())) files.deleteById(l.getFileName());
        looks.delete(l);
    }

    /** box = x1, y1, x2, y2 as parts (0..1) of the picture. */
    static byte[] cut(byte[] jpeg, double[] box) {
        try {
            BufferedImage img = ImageIO.read(new ByteArrayInputStream(jpeg));
            if (img == null) throw new BusinessException("Picha haisomeki, omba picha mpya");
            int x = (int) Math.round(box[0] * img.getWidth()), y = (int) Math.round(box[1] * img.getHeight());
            int w = Math.min(img.getWidth(), (int) Math.round(box[2] * img.getWidth())) - x;
            int h = Math.min(img.getHeight(), (int) Math.round(box[3] * img.getHeight())) - y;
            if (w < 20 || h < 40) throw new BusinessException("Mtu huyu yuko mbali mno, nguo hazionekani vizuri");
            BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
            out.getGraphics().drawImage(img.getSubimage(x, y, w, h), 0, 0, null);
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            var writer = ImageIO.getImageWritersByFormatName("jpg").next();
            var p = writer.getDefaultWriteParam();
            p.setCompressionMode(javax.imageio.ImageWriteParam.MODE_EXPLICIT);
            p.setCompressionQuality(0.92f); // colours are what matters here
            try (var ios = ImageIO.createImageOutputStream(b)) {
                writer.setOutput(ios);
                writer.write(null, new javax.imageio.IIOImage(out, null, null), p);
            } finally {
                writer.dispose();
            }
            return b.toByteArray();
        } catch (IOException e) {
            throw new BusinessException("Picha haisomeki, omba picha mpya");
        }
    }
}
