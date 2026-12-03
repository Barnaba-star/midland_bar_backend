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
    @Autowired com.midland.bar.Bar.Catalog.CatalogItemRepository catalogRepository;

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

    @SuppressWarnings("unchecked")
    @Test
    void ulezIsAddedInTheStoreAndItsHudumaArePickedAsPieces() {
        // Simamia Store > Ongeza malighafi: Ulezi, no pieces yet.
        CutService.NewRequest r = new CutService.NewRequest();
        r.setName("Ulezi test");
        r.setUnit("Kilo");
        r.setBuyingPrice(2500);
        Map<String, Object> ulezi = cutService.create(r).getData();
        assertNotNull(ulezi);
        assertTrue(((List<?>) ulezi.get("pieces")).isEmpty());
        String rawUid = (String) ulezi.get("uid");
        assertTrue(cutService.items().getData().stream().anyMatch(i -> rawUid.equals(i.get("uid"))), "waits in Kugawanya");

        // A Huduma already registered: Uji wa Ulezi.
        BarServiceDTO s = new BarServiceDTO();
        s.setKind("SERVICE");
        s.setCategory("FOOD");
        s.setServiceName("Uji wa Ulezi test");
        s.setPrice(500);
        s.setStockSource("NONE");
        BarServiceEntity uji = barService.saveBarService(s).getData();
        assertNotNull(uji);

        // Kugawanya > Vipande: tap the Huduma.
        Map<String, Object> view = cutService.setPieces(rawUid, List.of(new CutPiece(null, null, 3, 5, uji.getUid()))).getData();
        assertNotNull(view);
        List<Map<String, Object>> pieces = (List<Map<String, Object>>) view.get("pieces");
        assertEquals(1, pieces.size());
        assertEquals("Uji wa Ulezi test", pieces.get(0).get("name"));
        String piece = (String) pieces.get(0).get("uid");
        BarServiceEntity linked = barServiceRepository.findById(uji.getUid()).orElseThrow();
        assertEquals(piece, linked.getStockSourceUid(), "Uji wa Ulezi sells from the piece");
        assertEquals(1, linked.getUnitsPerSale());
        assertEquals(1, ((List<?>) pieces.get(0).get("services")).size());

        // Cook: 10 kilo of the 20 in the store gave 40.
        BarServiceEntity raw = barServiceRepository.findById(rawUid).orElseThrow();
        raw.setStockQuantity(20000);
        barServiceRepository.save(raw);
        CutService.CutRequest cut = new CutService.CutRequest();
        cut.setRawUid(rawUid);
        cut.setUnitsUsed(10000);
        CutService.Count c = new CutService.Count();
        c.setUid(piece);
        c.setCount(40);
        cut.setPieces(List.of(c));
        assertNotNull(cutService.cut(cut).getData());
        assertEquals(10000, barServiceRepository.findById(rawUid).orElseThrow().getStockQuantity());
        assertEquals(40, barServiceRepository.findById(piece).orElseThrow().getStockQuantity());
    }

    @Test
    void everyStoreMalighafiShowsInKugawanya() {
        BarServiceDTO dto = new BarServiceDTO();
        dto.setKind("STOCK_ITEM");
        dto.setCategory("FOOD");
        dto.setServiceName("Mahindi store test");
        dto.setUnit("Kilo");
        dto.setBuyingPrice(1500);
        dto.setUnitLadder(CutService.rawLadder("Kilo"));
        BarServiceEntity mahindi = barService.saveBarService(dto).getData();
        assertNotNull(mahindi);
        Map<String, Object> row = cutService.items().getData().stream()
                .filter(i -> mahindi.getUid().equals(i.get("uid"))).findFirst().orElse(null);
        assertNotNull(row, "a plain store item is listed in Kugawanya");
        assertEquals(false, row.get("cutSource"));
    }

    @Test
    void aMalighafiFromTheMainOfficeTakesItsNameAndUnit() {
        com.midland.bar.Bar.Catalog.CatalogItem c = new com.midland.bar.Bar.Catalog.CatalogItem();
        c.setName("Ulezi HQ test");
        c.setCategory("KIPIMO");
        c.setMethod("CUT");
        c.setUnit("Kilo");
        c = catalogRepository.save(c);
        String cuid = c.getUid();
        assertTrue(cutService.catalog().getData().stream().anyMatch(m -> cuid.equals(m.get("uid")) && Boolean.FALSE.equals(m.get("added"))));

        CutService.NewRequest r = new CutService.NewRequest();
        r.setCatalogUid(cuid);
        r.setBuyingPrice(2000);
        Map<String, Object> made = cutService.create(r).getData();
        assertNotNull(made, cutService.create(r).getMessage());
        assertEquals("Ulezi HQ test", made.get("name"));
        assertEquals(1000, made.get("unitsPerPack"));
        assertEquals(cuid, barServiceRepository.findById((String) made.get("uid")).orElseThrow().getCatalogUid());
        assertTrue(cutService.catalog().getData().stream().anyMatch(m -> cuid.equals(m.get("uid")) && Boolean.TRUE.equals(m.get("added"))));
        assertEquals(made.get("uid"), cutService.create(r).getData().get("uid"), "picked twice: still one");
    }

    @Test
    void aRawMaterialNeedsAName() {
        CutService.NewRequest r = bisi();
        r.setName(" ");
        assertNull(cutService.create(r).getData());
    }
}
