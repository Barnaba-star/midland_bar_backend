package com.midland.bar.Bar;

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

/** Huduma > Andika mwenyewe (owner, 2026-12-07): Nyama ya Mbuzi sold by Mshikaki, Portion and Nusu. */
@SpringBootTest
@org.junit.jupiter.api.Tag("local")
@Transactional
class FoodVipimoTest {

    @Autowired UserRepository userRepository;
    @Autowired CutService cutService;
    @Autowired BarServiceRepository barServiceRepository;

    @BeforeEach
    void setUp() {
        User user = userRepository.findByUsernameForAuthentication("root@root.com");
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(user, null, List.of()));
    }

    private CutService.Vipimo v(String name, int price) {
        CutService.Vipimo x = new CutService.Vipimo();
        x.setName(name);
        x.setPrice(price);
        return x;
    }

    @SuppressWarnings("unchecked")
    @Test
    void oneHudumaInSeveralVipimoEachSellsFromItsPiece() {
        CutService.FoodRequest r = new CutService.FoodRequest();
        r.setName("Mbuzi Choma test");
        r.setMalighafiName("Nyama ya Mbuzi test");
        r.setUnit("Kilo");
        r.setVipimo(List.of(v("Mshikaki", 2000), v("Portion", 6000), v("Nusu", 15000)));
        var res = cutService.food(r);
        assertNotNull(res.getData(), res.getMessage());
        List<Map<String, Object>> pieces = (List<Map<String, Object>>) res.getData().get("pieces");
        assertEquals(3, pieces.size());
        for (Map<String, Object> p : pieces) {
            List<Map<String, Object>> services = (List<Map<String, Object>>) p.get("services");
            assertEquals(1, services.size(), "each kipimo has its huduma");
            BarServiceEntity sold = barServiceRepository.findById((String) services.get(0).get("uid")).orElseThrow();
            assertEquals(p.get("uid"), sold.getStockSourceUid());
            assertTrue(sold.getServiceName().startsWith("Mbuzi Choma test "));
        }
        BarServiceEntity nusu = barServiceRepository.findAll().stream()
                .filter(s -> "Mbuzi Choma test Nusu".equals(s.getServiceName())).findFirst().orElseThrow();
        assertEquals(15000, nusu.getPrice());

        CutService.FoodRequest bad = new CutService.FoodRequest();
        bad.setName("X");
        bad.setMalighafiName("Nyama ya Mbuzi test");
        bad.setVipimo(List.of(v("Robo", 0)));
        assertNull(cutService.food(bad).getData());
    }
}
