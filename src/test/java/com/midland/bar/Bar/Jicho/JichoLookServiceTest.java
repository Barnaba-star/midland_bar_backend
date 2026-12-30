package com.midland.bar.Bar.Jicho;

import com.midland.bar.Utils.Exceptions.BusinessException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** "Huyu ni ...": cuts the right person, one answer per person on a picture, forgotten after the day. */
class JichoLookServiceTest {

    private final Map<String, JichoLook> rows = new LinkedHashMap<>();
    private final Map<String, StoredFile> stored = new HashMap<>();
    private JichoLookService service;
    private byte[] picture;

    @BeforeEach
    void setUp() throws Exception {
        JichoLookRepository looks = mock(JichoLookRepository.class);
        StoredFileRepository files = mock(StoredFileRepository.class);
        when(looks.save(any())).thenAnswer(i -> { JichoLook l = i.getArgument(0); rows.put(l.getUid(), l); return l; });
        doAnswer(i -> rows.remove(((JichoLook) i.getArgument(0)).getUid())).when(looks).delete(any(JichoLook.class));
        when(looks.findById(any())).thenAnswer(i -> Optional.ofNullable(rows.get((String) i.getArgument(0))));
        when(looks.findByBranchUidAndDayOrderByUidAsc(any(), any())).thenAnswer(i -> rows.values().stream()
                .filter(l -> l.getBranchUid().equals(i.getArgument(0)) && l.getDay().equals(i.getArgument(1))).toList());
        when(looks.findByBranchUidAndSourceKey(any(), any())).thenAnswer(i -> rows.values().stream()
                .filter(l -> l.getBranchUid().equals(i.getArgument(0)) && l.getSourceKey().equals(i.getArgument(1))).toList());
        when(looks.findByBranchUidAndStaffUid(any(), any())).thenAnswer(i -> rows.values().stream()
                .filter(l -> l.getBranchUid().equals(i.getArgument(0)) && l.getStaffUid().equals(i.getArgument(1))).toList());
        when(looks.findByDayBefore(any())).thenAnswer(i -> rows.values().stream()
                .filter(l -> l.getDay().isBefore(i.getArgument(0))).toList());
        when(files.save(any())).thenAnswer(i -> { StoredFile f = i.getArgument(0); stored.put(f.getName(), f); return f; });
        when(files.existsById(any())).thenAnswer(i -> stored.containsKey((String) i.getArgument(0)));
        when(files.findById(any())).thenAnswer(i -> Optional.ofNullable(stored.get((String) i.getArgument(0))));
        doAnswer(i -> stored.remove((String) i.getArgument(0))).when(files).deleteById(any());
        service = new JichoLookService(looks, files);

        BufferedImage img = new BufferedImage(400, 200, BufferedImage.TYPE_INT_RGB);
        var g = img.createGraphics();
        g.setColor(Color.RED);
        g.fillRect(200, 0, 200, 200);
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        ImageIO.write(img, "jpg", b);
        picture = b.toByteArray();
    }

    private static final double[] RIGHT = {0.6, 0.1, 0.9, 0.9};

    @Test
    void cutsOnlyThatPerson() throws Exception {
        BufferedImage out = ImageIO.read(new ByteArrayInputStream(JichoLookService.cut(picture, RIGHT)));
        assertEquals(120, out.getWidth());
        assertEquals(160, out.getHeight());
        assertTrue(new Color(out.getRGB(60, 80)).getRed() > 200);
        assertThrows(BusinessException.class, () -> JichoLookService.cut(picture, new double[]{0.1, 0.1, 0.12, 0.2}));
    }

    @Test
    void sayingItAgainReplacesAndUnsayingRemoves() {
        service.say("b", "juma", "c1", "pic#0", picture, RIGHT, "ceo");
        service.say("b", "asha", "c1", "pic#0", picture, RIGHT, "ceo");
        assertEquals(List.of("asha"), service.today("b").stream().map(JichoLook::getStaffUid).toList());
        assertEquals(1, stored.size());
        JichoLook l = service.today("b").getFirst();
        assertEquals("0.6,0.1,0.9,0.9", l.getBox());
        assertTrue(service.file("b", l.getUid()).isPresent());
        assertTrue(service.file("other", l.getUid()).isEmpty());
        service.unsay("b", "pic#0");
        assertTrue(rows.isEmpty() && stored.isEmpty());
    }

    @Test
    void yesterdayAndWithdrawnStaffAreDeletedForGood() {
        service.say("b", "juma", "c1", "p#0", picture, RIGHT, "ceo");
        service.say("b", "asha", "c1", "p#1", picture, RIGHT, "ceo");
        rows.values().iterator().next().setDay(JichoLookService.today().minusDays(1));
        service.forgetOldDays();
        assertEquals(1, rows.size());
        service.eraseStaff("b", "asha");
        assertTrue(rows.isEmpty() && stored.isEmpty());
    }
}
