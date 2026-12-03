package com.midland.bar.Bar;

import com.midland.bar.Bar.Cut.CutPiece;
import com.midland.bar.Bar.Cut.CutService;
import com.midland.bar.Bar.Dto.*;
import com.midland.bar.Bar.Model.*;
import com.midland.bar.Bar.Repository.BarServiceRepository;
import com.midland.bar.Bar.Service.BarService;
import com.midland.bar.Bar.Service.StaffSellService;
import com.midland.bar.Uaa.Model.User;
import com.midland.bar.Uaa.Repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Kugawanya > Ongeza malighafi (owner, 2026-12-03): Mahindi ya Bisi bought by
 * the kilo, roasted into bakuli; a Bisi service sells from the bakuli. Against
 * the local database, rolled back.
 */
@SpringBootTest
@org.junit.jupiter.api.Tag("local")
@Transactional
class CutNewRawTest {

    private static final String LOGIN = "root@root.com";

    @Autowired UserRepository userRepository;
    @Autowired CutService cutService;
    @Autowired BarService barService;
    @Autowired StaffSellService staffSellService;
    @Autowired BarServiceRepository barServiceRepository;
    @Autowired com.midland.bar.Bar.Service.WorkShiftService workShiftService;

    @BeforeEach
    void setUp() {
        User user = userRepository.findByUsernameForAuthentication(LOGIN);
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(user, null, List.of()));
        workShiftService.open();
    }

    private CutService.NewRequest bisi() {
        CutService.NewRequest r = new CutService.NewRequest();
        r.setName("Mahindi ya Bisi test");
        r.setUnit("Kilo");
        r.setBuyingPrice(3000);
        r.setPieces(List.of(new CutPiece(null, "Bakuli", 12, 16)));
        return r;
    }

    @SuppressWarnings("unchecked")
    @Test
    void bisiIsRegisteredCutIntoBakuliAndSoldFromThem() {
        Map<String, Object> made = cutService.create(bisi()).getData();
        assertNotNull(made, cutService.create(bisi()).getMessage());
        String rawUid = (String) made.get("uid");
        assertEquals(1000, made.get("unitsPerPack"), "bought by the kilo, counted in grams");
        List<Map<String, Object>> pieces = (List<Map<String, Object>>) made.get("pieces");
        assertEquals(1, pieces.size());
        String bakuli = (String) pieces.get(0).get("uid");

        // The same name again uses the same raw item, not a second one.
        assertEquals(rawUid, cutService.create(bisi()).getData().get("uid"));

        BarServiceEntity raw = barServiceRepository.findById(rawUid).orElseThrow();
        raw.setStockQuantity(5000); // 5 kilo in the store
        barServiceRepository.save(raw);

        CutService.CutRequest cut = new CutService.CutRequest();
        cut.setRawUid(rawUid);
        cut.setUnitsUsed(2000);
        CutService.Count c = new CutService.Count();
        c.setUid(bakuli);
        c.setCount(30);
        cut.setPieces(List.of(c));
        assertNotNull(cutService.cut(cut).getData());
        assertEquals(3000, barServiceRepository.findById(rawUid).orElseThrow().getStockQuantity());
        assertEquals(30, barServiceRepository.findById(bakuli).orElseThrow().getStockQuantity());

        // Huduma > Bisi: 1 bakuli a sale.
        BarServiceDTO s = new BarServiceDTO();
        s.setKind("SERVICE");
        s.setCategory("FOOD");
        s.setServiceName("Bisi test");
        s.setPrice(1000);
        s.setStockSource(bakuli);
        s.setUnitsPerSale(1);
        BarServiceEntity service = barService.saveBarService(s).getData();
        assertNotNull(service);

        assertEquals(bakuli, service.getStockSourceUid(), "Bisi sells from the bakuli");
        assertEquals(1, service.getUnitsPerSale());
    }

    @Test
    void aRawMaterialNeedsANameAndAPiece() {
        CutService.NewRequest r = bisi();
        r.setName(" ");
        assertNull(cutService.create(r).getData());
        r = bisi();
        r.setPieces(List.of());
        assertNull(cutService.create(r).getData());
    }
}
