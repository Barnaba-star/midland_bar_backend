package com.midland.bar.Bar.Catalog;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import java.util.*;

/**
 * Huduma na Malighafi (owner, 2026-12-03), on start-up:
 * - the first groups when there are none: Vinywaji, Juisi, Chakula, Shisha, Pool Table;
 * - every Huduma without a group goes to the first group of its kind (the
 *   drinks already in the catalog land in Vinywaji);
 * - the first Vipimo when there are none: Kilo, Lita, and every measure the
 *   catalog already uses (Mshikaki, Portion, Sahani...).
 * Idempotent: once filled, nothing more is added.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class CatalogSetupSeed implements ApplicationRunner {

    private final CatalogGroupRepository groupRepository;
    private final CatalogScaleRepository scaleRepository;
    private final CatalogItemRepository catalogRepository;

    @Override
    public void run(ApplicationArguments args) {
        try {
            seed();
        } catch (Exception e) {
            log.warn("Huduma na Malighafi seed failed: {}", e.getMessage());
        }
    }

    void seed() {
        List<CatalogGroup> groups = groupRepository.findAllSorted();
        if (groups.isEmpty()) {
            String[][] first = {{"Vinywaji", "DRINK"}, {"Juisi", "JUICE"}, {"Chakula", "FOOD"}, {"Shisha", "SHISHA"}, {"Pool Table", "POOL"}};
            int i = 1;
            for (String[] f : first) {
                CatalogGroup g = new CatalogGroup();
                g.setName(f[0]);
                g.setBaseCategory(f[1]);
                g.setSortOrder(i++);
                groupRepository.save(g);
            }
            groups = groupRepository.findAllSorted();
        }
        Map<String, String> firstOfKind = new HashMap<>();
        for (CatalogGroup g : groups)
            firstOfKind.putIfAbsent(g.getBaseCategory(), g.getUid());
        List<CatalogItem> items = catalogRepository.findAllSorted();
        int placed = 0;
        for (CatalogItem c : items) {
            if (c.getGroupUid() != null || !CatalogController.BASES.contains(c.getCategory()))
                continue;
            String g = firstOfKind.get(c.getCategory());
            if (g == null)
                continue;
            c.setGroupUid(g);
            catalogRepository.save(c);
            placed++;
        }
        if (scaleRepository.findAllSorted().isEmpty()) {
            Set<String> names = new LinkedHashSet<>(List.of("Kilo", "Lita"));
            for (CatalogItem c : items) {
                if (!CatalogController.KIPIMO.equals(c.getCategory()))
                    continue;
                if (c.getUnit() != null && !c.getUnit().isBlank())
                    names.add(c.getUnit().trim());
                c.getCutPieces().forEach(p -> { if (p.getName() != null && !p.getName().isBlank()) names.add(p.getName().trim()); });
                c.getLadder().forEach(l -> { if (l.getName() != null && !l.getName().isBlank()) names.add(l.getName().trim()); });
            }
            Set<String> seen = new HashSet<>();
            for (String n : names) {
                if (!seen.add(n.toLowerCase()))
                    continue;
                CatalogScale s = new CatalogScale();
                s.setName(n);
                scaleRepository.save(s);
            }
            log.info("Huduma na Malighafi: {} vipimo seeded", seen.size());
        }
        if (placed > 0)
            log.info("Huduma na Malighafi: {} huduma placed in groups", placed);
    }
}
