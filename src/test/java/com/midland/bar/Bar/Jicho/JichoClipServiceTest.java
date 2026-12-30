package com.midland.bar.Bar.Jicho;

import com.midland.bar.Utils.Exceptions.BusinessException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Short videos: once per request, only for their branch, gone after 7 days. */
class JichoClipServiceTest {

    private final Map<String, JichoClip> rows = new LinkedHashMap<>();
    private final Map<String, StoredFile> stored = new HashMap<>();
    private JichoClipService service;
    private byte[] mp4;

    @BeforeEach
    void setUp() {
        JichoClipRepository clips = mock(JichoClipRepository.class);
        StoredFileRepository files = mock(StoredFileRepository.class);
        when(clips.save(any())).thenAnswer(i -> { JichoClip c = i.getArgument(0); rows.put(c.getUid(), c); return c; });
        doAnswer(i -> rows.remove(((JichoClip) i.getArgument(0)).getUid())).when(clips).delete(any(JichoClip.class));
        when(clips.findById(any())).thenAnswer(i -> Optional.ofNullable(rows.get((String) i.getArgument(0))));
        when(clips.existsByBranchUidAndSourceKey(any(), any())).thenAnswer(i -> rows.values().stream()
                .anyMatch(c -> c.getBranchUid().equals(i.getArgument(0)) && c.getSourceKey().equals(i.getArgument(1))));
        when(clips.countByBranchUidAndCreatedAtAfter(any(), any())).thenAnswer(i -> rows.values().stream()
                .filter(c -> c.getBranchUid().equals(i.getArgument(0)) && c.getCreatedAt().isAfter(i.getArgument(1))).count());
        when(clips.findByCreatedAtBefore(any())).thenAnswer(i -> rows.values().stream()
                .filter(c -> c.getCreatedAt().isBefore(i.getArgument(0))).toList());
        when(files.save(any())).thenAnswer(i -> { StoredFile f = i.getArgument(0); stored.put(f.getName(), f); return f; });
        when(files.existsById(any())).thenAnswer(i -> stored.containsKey((String) i.getArgument(0)));
        when(files.findById(any())).thenAnswer(i -> Optional.ofNullable(stored.get((String) i.getArgument(0))));
        doAnswer(i -> stored.remove((String) i.getArgument(0))).when(files).deleteById(any());
        service = new JichoClipService(clips, files);
        mp4 = new byte[2000];
        System.arraycopy("ftyp".getBytes(), 0, mp4, 4, 4);
    }

    private JichoClip clip(String branch, String key) {
        JichoClip c = new JichoClip();
        c.setBranchUid(branch);
        c.setCameraUid("c");
        c.setSourceKey(key);
        return c;
    }

    @Test
    void keptOnceAndOnlyForItsBranch() {
        JichoClip c = clip("b1", "k");
        assertTrue(service.keep(c, mp4));
        assertFalse(service.keep(clip("b1", "k"), mp4));
        assertEquals(1, stored.size());
        assertTrue(service.file("b1", c.getUid()).isPresent());
        assertTrue(service.file("b2", c.getUid()).isEmpty());
        assertThrows(BusinessException.class, () -> service.remove("b2", c.getUid()));
        service.remove("b1", c.getUid());
        assertTrue(rows.isEmpty() && stored.isEmpty());
    }

    @Test
    void onlyAVideoAndNotTooManyADay() {
        assertThrows(BusinessException.class, () -> service.keep(clip("b1", "x"), new byte[2000]));
        assertThrows(BusinessException.class, () -> service.keep(clip("b1", "x"), null));
        for (int i = 0; i < JichoClipService.MAX_A_DAY; i++) assertTrue(service.keep(clip("b1", "k" + i), mp4));
        assertFalse(service.keep(clip("b1", "one more"), mp4));
        assertTrue(service.keep(clip("b2", "k0"), mp4));
    }

    @Test
    void goneAfterSevenDays() {
        JichoClip old = clip("b1", "old"), fresh = clip("b1", "new");
        service.keep(old, mp4);
        service.keep(fresh, mp4);
        old.setCreatedAt(LocalDateTime.now().minusDays(7).minusMinutes(1));
        fresh.setCreatedAt(LocalDateTime.now().minusDays(6));
        assertTrue(service.file("b1", old.getUid()).isEmpty());
        service.forgetOld();
        assertEquals(Set.of(fresh.getUid()), rows.keySet());
        assertEquals(1, stored.size());
    }
}
