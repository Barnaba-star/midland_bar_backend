package com.midland.bar.Bar.Jicho;

import com.midland.bar.Utils.Exceptions.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

/** Keeps the short videos of the branches, for 7 days. */
@Service
@RequiredArgsConstructor
public class JichoClipService {

    static final int KEEP_DAYS = 7, MAX_A_DAY = 20, MAX_BYTES = 9_000_000;

    private final JichoClipRepository clips;
    private final StoredFileRepository files;

    private static LocalDateTime oldest() {
        return LocalDateTime.now().minusDays(KEEP_DAYS);
    }

    public List<Map<String, Object>> list(String branchUid) {
        return clips.findTop200ByBranchUidAndCreatedAtAfterOrderByCreatedAtDesc(branchUid, oldest()).stream().map(c -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("uid", c.getUid());
            m.put("cameraUid", c.getCameraUid());
            m.put("cameraName", c.getCameraName());
            m.put("eventUid", c.getEventUid());
            m.put("takenAt", c.getTakenAt());
            m.put("seconds", c.getSeconds());
            m.put("sound", Boolean.TRUE.equals(c.getSound()));
            m.put("askedBy", c.getAskedBy());
            return m;
        }).toList();
    }

    public boolean full(String branchUid) {
        return clips.countByBranchUidAndCreatedAtAfter(branchUid, LocalDate.now().atStartOfDay()) >= MAX_A_DAY;
    }

    /** @return false when it is here already or today's videos are enough. */
    @Transactional
    public boolean keep(JichoClip c, byte[] video) {
        if (video == null || video.length < 1000 || video[4] != 'f' || video[5] != 't' || video[6] != 'y' || video[7] != 'p')
            throw new BusinessException("Video haisomeki");
        if (video.length > MAX_BYTES) throw new BusinessException("Video ni kubwa mno");
        if (clips.existsByBranchUidAndSourceKey(c.getBranchUid(), c.getSourceKey()) || full(c.getBranchUid())) return false;
        StoredFile sf = new StoredFile();
        sf.setName("jcv-" + UUID.randomUUID() + ".mp4");
        sf.setContentType("video/mp4");
        sf.setData(video);
        files.save(sf);
        c.setFileName(sf.getName());
        clips.save(c);
        return true;
    }

    public Optional<StoredFile> file(String branchUid, String uid) {
        return clips.findById(uid).filter(c -> branchUid.equals(c.getBranchUid()) && c.getCreatedAt().isAfter(oldest()))
                .flatMap(c -> files.findById(c.getFileName()));
    }

    @Transactional
    public void remove(String branchUid, String uid) {
        erase(clips.findById(uid).filter(c -> branchUid.equals(c.getBranchUid()))
                .orElseThrow(() -> new BusinessException("Video hiyo haipo")));
    }

    @Scheduled(cron = "0 25 * * * *")
    @Transactional
    public void forgetOld() {
        clips.findByCreatedAtBefore(oldest()).forEach(this::erase);
    }

    private void erase(JichoClip c) {
        if (files.existsById(c.getFileName())) files.deleteById(c.getFileName());
        clips.delete(c);
    }
}
