package com.midland.bar.Bar;

import com.midland.bar.Bar.Catalog.*;
import com.midland.bar.Bar.Cut.CutPiece;
import com.midland.bar.Bar.Cut.CutService;
import com.midland.bar.Bar.Model.BarServiceEntity;
import com.midland.bar.Bar.Repository.BarServiceRepository;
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
 * Huduma na Malighafi (owner, 2026-12-03): the main office sets a group, a
 * Huduma in it and the Mgawanyo of a malighafi (Nyama by the Kilo into
 * Mshikaki that goes to Mshikaki Nyama); a branch taking them gets the piece
 * linked to its service by itself, whichever it takes first.
 */
@SpringBootTest
@org.junit.jupiter.api.Tag("local")
@Transactional
class MgawanyoTest {

    @Autowired UserRepository userRepository;
    @Autowired CatalogController catalogController;
    @Autowired CatalogSetupController setupController;
    @Autowired CutService cutService;
    @Autowired BarServiceRepository barServiceRepository;

    @BeforeEach
    void setUp() {
        User user = userRepository.findByUsernameForAuthentication("root@root.com");
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(user, null, List.of(new org.springframework.security.core.authority.SimpleGrantedAuthority("ROOT"))));
    }

    private CatalogItem huduma(String groupUid) {
        CatalogItem h = new CatalogItem();
        h.setName("Mshikaki Nyama mg test");
        h.setGroupUid(groupUid);
        CatalogItem saved = catalogController.save(h).getData();
        assertNotNull(saved, catalogController.save(h).getMessage());
        assertEquals("FOOD", saved.getCategory());
        return saved;
    }

    private CatalogItem nyama(String hudumaUid) {
        CatalogItem k = new CatalogItem();
        k.setName("Nyama mg test");
        k.setCategory("KIPIMO");
        k.setMethod("CUT");
        k.setUnit("Kilo");
        k.setCutPieces(new java.util.ArrayList<>(List.of(new CutPiece(null, "Mshikaki", 8, 10, null, hudumaUid))));
        CatalogItem saved = catalogController.save(k).getData();
        assertNotNull(saved);
        return saved;
    }

    private BarServiceEntity takeHuduma(CatalogItem h) {
        CatalogController.Pick p = new CatalogController.Pick();
        p.setCatalogUid(h.getUid());
        p.setPrice(1500);
        CatalogController.PickRequest r = new CatalogController.PickRequest();
        r.setItems(List.of(p));
        Map<String, Object> res = catalogController.addToBranch(r).getData().get(0);
        assertEquals(true, res.get("ok"), String.valueOf(res.get("message")));
        return barServiceRepository.findById((String) res.get("serviceUid")).orElseThrow();
    }

    @SuppressWarnings("unchecked")
    private String pieceOf(String rawUid) {
        Map<String, Object> row = cutService.items().getData().stream().filter(i -> rawUid.equals(i.get("uid"))).findFirst().orElseThrow();
        List<Map<String, Object>> pieces = (List<Map<String, Object>>) row.get("pieces");
        assertEquals(1, pieces.size());
        assertEquals("Mshikaki", pieces.get(0).get("name"));
        return (String) pieces.get(0).get("uid");
    }

    private CatalogGroup chakula() {
        CatalogGroup g = new CatalogGroup();
        g.setName("Chakula mg test");
        g.setBaseCategory("FOOD");
        CatalogGroup saved = setupController.saveGroup(g).getData();
        assertNotNull(saved);
        return saved;
    }

    @Test
    void hudumaFirstThenMalighafi() {
        CatalogItem h = huduma(chakula().getUid());
        CatalogItem k = nyama(h.getUid());
        BarServiceEntity svc = takeHuduma(h);
        CutService.NewRequest r = new CutService.NewRequest();
        r.setCatalogUid(k.getUid());
        String rawUid = (String) cutService.create(r).getData().get("uid");
        String piece = pieceOf(rawUid);
        assertEquals(piece, barServiceRepository.findById(svc.getUid()).orElseThrow().getStockSourceUid());
    }

    @Test
    void malighafiFirstThenHuduma() {
        CatalogItem h = huduma(chakula().getUid());
        CatalogItem k = nyama(h.getUid());
        CutService.NewRequest r = new CutService.NewRequest();
        r.setCatalogUid(k.getUid());
        String rawUid = (String) cutService.create(r).getData().get("uid");
        String piece = pieceOf(rawUid);
        BarServiceEntity svc = takeHuduma(h);
        assertEquals(piece, barServiceRepository.findById(svc.getUid()).orElseThrow().getStockSourceUid());
    }

    @Test
    void aChangedMgawanyoReachesTheBranch() {
        CatalogItem h = huduma(chakula().getUid());
        CatalogItem k = nyama(h.getUid());
        CutService.NewRequest r = new CutService.NewRequest();
        r.setCatalogUid(k.getUid());
        String rawUid = (String) cutService.create(r).getData().get("uid");
        pieceOf(rawUid);
        k.setCutPieces(new java.util.ArrayList<>(List.of(new CutPiece(null, "Mshikaki", 8, 10, null, h.getUid()),
                new CutPiece(null, "Portion", 3, 4))));
        assertNotNull(catalogController.save(k).getData());
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> pieces = (List<Map<String, Object>>) cutService.items().getData().stream()
                .filter(i -> rawUid.equals(i.get("uid"))).findFirst().orElseThrow().get("pieces");
        assertEquals(2, pieces.size(), "Portion added by itself");
    }

    @Test
    void groupsAndScales() {
        CatalogGroup g = chakula();
        CatalogGroup dup = new CatalogGroup();
        dup.setName("chakula MG TEST");
        dup.setBaseCategory("FOOD");
        assertNull(setupController.saveGroup(dup).getData(), "same name twice");
        huduma(g.getUid());
        assertNull(setupController.deleteGroup(g.getUid()).getData(), "a group with huduma stays");
        CatalogScale s = new CatalogScale();
        s.setName("Pande mg test");
        assertNotNull(setupController.saveScale(s).getData());
        assertTrue(setupController.scales().getData().stream().anyMatch(x -> "Pande mg test".equals(x.getName())));
    }
}
