package com.midland.bar.Bar.Catalog;

import com.midland.bar.Config.Security.LoggerUser;
import com.midland.bar.Config.Security.MainOfficeRoles;
import com.midland.bar.Uaa.Model.User;
import com.midland.bar.Utils.Responses.ResponseStatus;
import com.midland.bar.Utils.Responses.Response;
import com.midland.bar.Utils.Responses.ResponseList;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Optional;

/**
 * Mipangilio > Huduma na Malighafi (owner, 2026-12-03): the groups the main
 * office's Huduma sit in and the Vipimo (scales) Mgawanyo picks from.
 * Everyone signed in reads them; ROOT, DIRECTOR and ADMIN change them.
 */
@Slf4j
@RestController
@RequestMapping("/catalog")
@RequiredArgsConstructor
public class CatalogSetupController {

    private final CatalogGroupRepository groupRepository;
    private final CatalogScaleRepository scaleRepository;
    private final CatalogItemRepository catalogRepository;

    @GetMapping("/groups")
    public ResponseList<CatalogGroup> groups() {
        return new ResponseList<>(groupRepository.findAllSorted());
    }

    @PostMapping("/groups/save")
    public Response<CatalogGroup> saveGroup(@RequestBody CatalogGroup body) {
        if (!canEdit())
            return new Response<>(null, "NOT_ALLOWED", ResponseStatus.WARNING);
        String name = body == null || body.getName() == null ? "" : body.getName().trim();
        if (name.isEmpty())
            return new Response<>(null, "Andika jina la kundi, mfano Chakula", ResponseStatus.WARNING);
        if (name.length() > 80)
            return new Response<>(null, "Jina ni refu mno", ResponseStatus.WARNING);
        String base = body.getBaseCategory() == null ? "FOOD" : body.getBaseCategory().trim().toUpperCase();
        if (!CatalogController.BASES.contains(base))
            return new Response<>(null, "Chagua aina ya kundi", ResponseStatus.WARNING);
        Optional<CatalogGroup> found = body.getUid() == null ? Optional.empty()
                : groupRepository.findById(body.getUid()).filter(g -> Boolean.TRUE.equals(g.getIsActive()));
        for (CatalogGroup g : groupRepository.findAllSorted())
            if (g.getName().equalsIgnoreCase(name) && (found.isEmpty() || !g.getUid().equals(found.get().getUid())))
                return new Response<>(null, "Kundi " + name + " lipo tayari", ResponseStatus.WARNING);
        CatalogGroup g = found.orElseGet(CatalogGroup::new);
        if (found.isPresent()) {
            g.update();
            // Its Huduma already carry a kind; changing it would move them between reports.
            if (!base.equals(g.getBaseCategory()) && hasItems(g.getUid()))
                return new Response<>(null, "Kundi lina huduma - aina yake haibadiliki", ResponseStatus.WARNING);
        } else {
            g.setSortOrder(groupRepository.findAllSorted().size() + 1);
        }
        g.setName(name);
        g.setBaseCategory(base);
        if (body.getSortOrder() != null)
            g.setSortOrder(body.getSortOrder());
        log.info("{} saved catalog group {} ({})", LoggerUser.getEmail(), name, base);
        return new Response<>(groupRepository.save(g));
    }

    @PostMapping("/groups/delete/{uid}")
    public Response<CatalogGroup> deleteGroup(@PathVariable String uid) {
        if (!canEdit())
            return new Response<>(null, "NOT_ALLOWED", ResponseStatus.WARNING);
        CatalogGroup g = groupRepository.findById(uid).filter(x -> Boolean.TRUE.equals(x.getIsActive())).orElse(null);
        if (g == null)
            return new Response<>(null, "Kundi halipo", ResponseStatus.WARNING);
        if (hasItems(uid))
            return new Response<>(null, "Kundi lina huduma - zihamishe au uzifute kwanza", ResponseStatus.WARNING);
        g.delete();
        return new Response<>(groupRepository.save(g));
    }

    @GetMapping("/scales")
    public ResponseList<CatalogScale> scales() {
        return new ResponseList<>(scaleRepository.findAllSorted());
    }

    @PostMapping("/scales/save")
    public Response<CatalogScale> saveScale(@RequestBody CatalogScale body) {
        if (!canEdit())
            return new Response<>(null, "NOT_ALLOWED", ResponseStatus.WARNING);
        String name = body == null || body.getName() == null ? "" : body.getName().trim();
        if (name.isEmpty())
            return new Response<>(null, "Andika jina la kipimo, mfano Portion", ResponseStatus.WARNING);
        if (name.length() > 60)
            return new Response<>(null, "Jina ni refu mno", ResponseStatus.WARNING);
        Optional<CatalogScale> found = body.getUid() == null ? Optional.empty()
                : scaleRepository.findById(body.getUid()).filter(x -> Boolean.TRUE.equals(x.getIsActive()));
        for (CatalogScale x : scaleRepository.findAllSorted())
            if (x.getName().equalsIgnoreCase(name) && (found.isEmpty() || !x.getUid().equals(found.get().getUid())))
                return new Response<>(null, "Kipimo " + name + " kipo tayari", ResponseStatus.WARNING);
        CatalogScale x = found.orElseGet(CatalogScale::new);
        if (found.isPresent())
            x.update();
        x.setName(name);
        return new Response<>(scaleRepository.save(x));
    }

    @PostMapping("/scales/delete/{uid}")
    public Response<CatalogScale> deleteScale(@PathVariable String uid) {
        if (!canEdit())
            return new Response<>(null, "NOT_ALLOWED", ResponseStatus.WARNING);
        CatalogScale x = scaleRepository.findById(uid).filter(s -> Boolean.TRUE.equals(s.getIsActive())).orElse(null);
        if (x == null)
            return new Response<>(null, "Kipimo hakipo", ResponseStatus.WARNING);
        x.delete();
        return new Response<>(scaleRepository.save(x));
    }

    private boolean hasItems(String groupUid) {
        List<CatalogItem> all = catalogRepository.findAllSorted();
        return all.stream().anyMatch(c -> groupUid.equals(c.getGroupUid()));
    }

    private static boolean canEdit() {
        User u = LoggerUser.getUser();
        return u != null && (MainOfficeRoles.seesAllRoles(u) || MainOfficeRoles.isAdmin(u));
    }
}
