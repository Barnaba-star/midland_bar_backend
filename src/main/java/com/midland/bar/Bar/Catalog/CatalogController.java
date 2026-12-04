package com.midland.bar.Bar.Catalog;

import com.midland.bar.Bar.Dto.BarServiceDTO;
import com.midland.bar.Bar.Model.BarServiceEntity;
import com.midland.bar.Bar.Model.ProductCategory;
import com.midland.bar.Bar.Repository.BarServiceRepository;
import com.midland.bar.Bar.Service.BarService;
import com.midland.bar.Config.Security.LoggerUser;
import com.midland.bar.Config.Security.MainOfficeRoles;
import com.midland.bar.Uaa.Model.User;
import com.midland.bar.Utils.Responses.Response;
import com.midland.bar.Utils.Responses.ResponseList;
import com.midland.bar.Utils.Responses.ResponseStatus;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.*;

/**
 * The main office's drink catalog (owner, 2026-11-14).
 *
 *  - Settings > Vinywaji: ROOT, DIRECTOR and ADMIN describe each drink once -
 *    name, flavour, size, bottles to a crate, barcodes.
 *  - POS > Setting > Huduma: a branch ticks the drinks it sells and gives
 *    each its own selling and buying price. That makes an ordinary product
 *    of the branch (counted, sold, reported like any other), remembering
 *    which catalog drink it came from. Done again, it only changes prices.
 */
@Slf4j
@RestController
@RequestMapping("/catalog")
@RequiredArgsConstructor
public class CatalogController {

    private final CatalogItemRepository catalogRepository;
    private final BarServiceRepository barServiceRepository;
    private final BarService barService;
    private final com.midland.bar.Bar.Cut.CutService cutService;
    private final CatalogGroupRepository groupRepository;

    static final String KIPIMO = "KIPIMO";
    static final String MAPISHI = "MAPISHI";
    private static final Set<String> CATEGORIES = Set.of("DRINK", "JUICE", KIPIMO, MAPISHI);
    /** Huduma that are not drinks (owner, 2026-12-03): only a selling price at the branch. */
    static final Set<String> PLAIN = Set.of("FOOD", "SHISHA", "POOL");
    static final Set<String> BASES = Set.of("DRINK", "JUICE", "FOOD", "SHISHA", "POOL");

    /** Everyone signed in reads it: the main office to edit, a branch to choose from. */
    @GetMapping("/items")
    public ResponseList<CatalogItem> items() {
        return new ResponseList<>(catalogRepository.findAllSorted());
    }

    @PostMapping("/save")
    public Response<CatalogItem> save(@RequestBody CatalogItem body) {
        if (!canEdit())
            return new Response<>(null, "NOT_ALLOWED", ResponseStatus.WARNING);
        if (body == null || body.getName() == null || body.getName().isBlank())
            return new Response<>(null, "Andika jina la kinywaji", ResponseStatus.WARNING);

        // The body is a fresh entity, so it always carries a uid (a new one
        // when the form sent none): an existing drink is one found by it.
        CatalogItem item;
        Optional<CatalogItem> found = body.getUid() == null ? Optional.empty()
                : catalogRepository.findById(body.getUid()).filter(c -> Boolean.TRUE.equals(c.getIsActive()));
        if (found.isPresent()) {
            item = found.get();
            item.update();
        } else {
            item = new CatalogItem();
            item.setCreatedBy(LoggerUser.getUser().getUid());
        }

        String barcode = clean(body.getBarcode());
        String packBarcode = clean(body.getPackBarcode());
        String qrCode = clean(body.getQrCode());
        if (barcode != null && barcode.equals(packBarcode))
            return new Response<>(null, "Barcode ya chupa na ya kreti haziwezi kuwa moja", ResponseStatus.WARNING);
        if (qrCode != null && qrCode.length() > 255)
            return new Response<>(null, "QR code ni ndefu mno", ResponseStatus.WARNING);
        for (String code : new String[]{barcode, packBarcode, qrCode}) {
            if (code == null)
                continue;
            if (code.length() > 64 && code != qrCode)
                return new Response<>(null, "Barcode ni ndefu mno", ResponseStatus.WARNING);
            for (CatalogItem other : catalogRepository.findByAnyBarcode(code))
                if (!other.getUid().equals(item.getUid()))
                    return new Response<>(null, "Barcode " + code + " tayari ni ya " + other.displayName(), ResponseStatus.WARNING);
        }

        String category = body.getCategory() == null ? "DRINK" : body.getCategory().trim().toUpperCase();
        if (KIPIMO.equals(category))
            return saveKipimo(item, body);
        if (MAPISHI.equals(category))
            return saveMapishi(item, body);
        // Huduma sit in a group (owner, 2026-12-03); the group says what kind they are.
        CatalogGroup group = body.getGroupUid() == null ? null
                : groupRepository.findById(body.getGroupUid()).filter(g -> Boolean.TRUE.equals(g.getIsActive())).orElse(null);
        if (body.getGroupUid() != null && group == null)
            return new Response<>(null, "Kundi hili halipo", ResponseStatus.WARNING);
        if (group != null)
            category = group.getBaseCategory();
        item.setGroupUid(group == null ? null : group.getUid());
        if (PLAIN.contains(category)) {
            item.setName(body.getName().trim());
            item.setFlavour(clean(body.getFlavour()));
            item.setSize(clean(body.getSize()));
            item.setCategory(category);
            item.setBrand(clean(body.getBrand()));
            item.setDrinkType(clean(body.getDrinkType()));
            item.setTaste(clean(body.getTaste()));
            item.setUnit(clean(body.getUnit()));
            item.setPackUnit(null);
            item.setUnitsPerPack(1);
            item.setBarcode(barcode);
            item.setPackBarcode(null);
            item.setQrCode(qrCode);
            item.setMethod(null);
            item.setLadder(new ArrayList<>());
            item.setCutPieces(new ArrayList<>());
            item.setRecipe(new ArrayList<>());
            log.info(LoggerUser.getEmail() + " saved catalog huduma " + item.displayName() + " (" + category + ")");
            return new Response<>(catalogRepository.save(item));
        }

        String packUnit = clean(body.getPackUnit());
        Integer perPack = body.getUnitsPerPack();
        if (packUnit != null && (perPack == null || perPack < 2))
            return new Response<>(null, "Sema chupa ngapi zinakaa kwenye " + packUnit, ResponseStatus.WARNING);

        item.setName(body.getName().trim());
        item.setFlavour(clean(body.getFlavour()));
        item.setSize(clean(body.getSize()));
        item.setCategory(CATEGORIES.contains(category) ? category : "DRINK");
        item.setBrand(clean(body.getBrand()));
        item.setDrinkType(clean(body.getDrinkType()));
        item.setTaste(clean(body.getTaste()));
        item.setUnit(clean(body.getUnit()) == null ? "Chupa" : clean(body.getUnit()));
        item.setPackUnit(packUnit);
        item.setUnitsPerPack(packUnit == null ? 1 : perPack);
        item.setBarcode(barcode);
        item.setPackBarcode(packBarcode);
        item.setQrCode(qrCode);
        item.setMethod(null);
        item.setLadder(new ArrayList<>());
        item.setCutPieces(new ArrayList<>());
        item.setRecipe(new ArrayList<>());
        log.info(LoggerUser.getEmail() + " saved catalog drink " + item.displayName());
        return new Response<>(catalogRepository.save(item));
    }

    /**
     * A stock item the kitchen uses (owner, 2026-11-14): either fixed measures
     * (LADDER) or bought by the kilo and cut into counted pieces (CUT).
     */
    private Response<CatalogItem> saveKipimo(CatalogItem item, CatalogItem body) {
        String method = "LADDER".equalsIgnoreCase(body.getMethod()) ? "LADDER" : "CUT";
        item.setName(body.getName().trim());
        item.setFlavour(clean(body.getFlavour()));
        item.setSize(clean(body.getSize()));
        item.setCategory(KIPIMO);
        item.setMethod(method);
        item.setBarcode(clean(body.getBarcode()));
        item.setPackBarcode(null);
        item.setQrCode(clean(body.getQrCode()));
        item.setPackUnit(null);
        item.setUnitsPerPack(1);
        item.setRecipe(new ArrayList<>());
        if ("LADDER".equals(method)) {
            List<com.midland.bar.Bar.Dto.LadderLevel> ladder;
            try {
                ladder = com.midland.bar.Bar.Service.UnitLadders.normalise(body.getLadder());
            } catch (com.midland.bar.Utils.Exceptions.BusinessException e) {
                return new Response<>(null, e.getMessage(), ResponseStatus.WARNING);
            }
            item.setLadder(new ArrayList<>(ladder));
            item.setCutPieces(new ArrayList<>());
            item.setUnit(ladder.get(ladder.size() - 1).getName());
        } else {
            String unit = clean(body.getUnit());
            item.setUnit(unit == null ? "Kilo" : unit);
            List<com.midland.bar.Bar.Cut.CutPiece> pieces = new ArrayList<>();
            Set<String> names = new HashSet<>();
            for (com.midland.bar.Bar.Cut.CutPiece p : body.getCutPieces() == null ? List.<com.midland.bar.Bar.Cut.CutPiece>of() : body.getCutPieces()) {
                String name = p == null ? null : clean(p.getName());
                if (name == null)
                    continue;
                if (!names.add(name.toLowerCase()))
                    return new Response<>(null, name + " imeandikwa mara mbili", ResponseStatus.WARNING);
                Integer min = p.getMin() == null || p.getMin() <= 0 ? null : p.getMin();
                Integer max = p.getMax() == null || p.getMax() <= 0 ? null : p.getMax();
                if (min != null && max != null && min > max)
                    return new Response<>(null, name + ": makadirio ya chini ni makubwa kuliko ya juu", ResponseStatus.WARNING);
                String svc = clean(p.getServiceCatalogUid());
                if (svc != null && catalogRepository.findById(svc).filter(x -> Boolean.TRUE.equals(x.getIsActive())
                        && !KIPIMO.equals(x.getCategory())).isEmpty())
                    return new Response<>(null, name + ": huduma uliyochagua haipo", ResponseStatus.WARNING);
                pieces.add(new com.midland.bar.Bar.Cut.CutPiece(null, name, min, max, null, svc));
            }
            // Pieces are optional (owner, 2026-12-03): each branch picks its
            // own Huduma as the pieces in Kugawanya malighafi.
            item.setCutPieces(pieces);
            item.setLadder(new ArrayList<>());
        }
        log.info(LoggerUser.getEmail() + " saved catalog kipimo " + item.displayName() + " (" + method + ")");
        return new Response<>(catalogRepository.save(item));
    }

    /**
     * A dish the main office describes once (owner, 2026-11-15): which vipimo
     * one sale takes and how much of each - "Wali samaki = 1 x Kipande
     * (Samaki) + 1 x Sahani (Mchele)". A branch then only adds its price.
     */
    private Response<CatalogItem> saveMapishi(CatalogItem item, CatalogItem body) {
        List<RecipePart> parts = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (RecipePart p : body.getRecipe() == null ? List.<RecipePart>of() : body.getRecipe()) {
            if (p == null || p.getKipimoUid() == null || p.getKipimoUid().isBlank())
                continue;
            CatalogItem k = catalogRepository.findById(p.getKipimoUid())
                    .filter(x -> Boolean.TRUE.equals(x.getIsActive()) && KIPIMO.equals(x.getCategory())).orElse(null);
            if (k == null)
                return new Response<>(null, "Chagua kila kipimo kutoka Vipimo", ResponseStatus.WARNING);
            if (!seen.add(k.getUid()))
                return new Response<>(null, k.displayName() + " kimeandikwa mara mbili - kiweke mara moja na kiasi chake", ResponseStatus.WARNING);
            String unit = clean(p.getUnit());
            String match = unit == null ? null : measures(k).stream().filter(m -> m.equalsIgnoreCase(unit)).findFirst().orElse(null);
            if (match == null)
                return new Response<>(null, "Chagua kipimo cha " + k.displayName() + " (" + String.join(", ", measures(k)) + ")", ResponseStatus.WARNING);
            int count = p.getCount() == null ? 0 : p.getCount();
            if (count < 1)
                return new Response<>(null, "Sema " + match + " ngapi za " + k.displayName(), ResponseStatus.WARNING);
            parts.add(new RecipePart(k.getUid(), match, count));
        }
        if (parts.isEmpty())
            return new Response<>(null, "Chagua angalau kipimo kimoja cha mapishi haya", ResponseStatus.WARNING);
        item.setName(body.getName().trim());
        item.setFlavour(clean(body.getFlavour()));
        item.setSize(clean(body.getSize()));
        item.setCategory(MAPISHI);
        item.setMethod(null);
        item.setUnit(clean(body.getUnit()) == null ? "Sahani" : clean(body.getUnit()));
        item.setPackUnit(null);
        item.setUnitsPerPack(1);
        item.setBarcode(clean(body.getBarcode()));
        item.setPackBarcode(null);
        item.setQrCode(clean(body.getQrCode()));
        item.setLadder(new ArrayList<>());
        item.setCutPieces(new ArrayList<>());
        item.setRecipe(parts);
        log.info(LoggerUser.getEmail() + " saved catalog dish " + item.displayName() + " (" + parts.size() + " vipimo)");
        return new Response<>(catalogRepository.save(item));
    }

    /**
     * What a dish may take of a kipimo: a measure of its ladder, or for one
     * that is cut, one of its pieces or the raw weight (Gramu, Kilo).
     */
    static List<String> measures(CatalogItem k) {
        List<String> out = new ArrayList<>();
        if ("LADDER".equals(k.getMethod())) {
            for (com.midland.bar.Bar.Dto.LadderLevel l : k.getLadder())
                out.add(l.getName());
        } else {
            for (com.midland.bar.Bar.Cut.CutPiece p : k.getCutPieces())
                out.add(p.getName());
            for (com.midland.bar.Bar.Dto.LadderLevel l : com.midland.bar.Bar.Cut.CutService.rawLadder(k.getUnit()))
                out.add(l.getName());
        }
        return out;
    }

    /** "3 x Mshikaki (Nyama) + 1 x Sahani (Mchele)" - what a dish takes, for the lists. */
    private String recipeText(CatalogItem dish, Map<String, CatalogItem> byUid) {
        List<String> bits = new ArrayList<>();
        for (RecipePart p : dish.getRecipe()) {
            CatalogItem k = byUid.get(p.getKipimoUid());
            bits.add(p.getCount() + " x " + p.getUnit() + " (" + (k == null ? "?" : k.displayName()) + ")");
        }
        return String.join(" + ", bits);
    }

    /** Set aside; branches that already sell it keep their product. */
    @PostMapping("/delete/{uid}")
    public Response<CatalogItem> delete(@PathVariable String uid) {
        if (!canEdit())
            return new Response<>(null, "NOT_ALLOWED", ResponseStatus.WARNING);
        Optional<CatalogItem> found = catalogRepository.findById(uid).filter(c -> Boolean.TRUE.equals(c.getIsActive()));
        if (found.isEmpty())
            return new Response<>(null, "Kinywaji hakipo", ResponseStatus.WARNING);
        if (KIPIMO.equals(found.get().getCategory())) {
            List<String> dishes = catalogRepository.findAllSorted().stream()
                    .filter(c -> MAPISHI.equals(c.getCategory()) && c.getRecipe().stream().anyMatch(p -> uid.equals(p.getKipimoUid())))
                    .map(CatalogItem::displayName).toList();
            if (!dishes.isEmpty())
                return new Response<>(null, "Kipimo hiki kipo kwenye mapishi: " + String.join(", ", dishes) + ". Kiondoe huko kwanza.", ResponseStatus.WARNING);
        }
        found.get().delete();
        return new Response<>(catalogRepository.save(found.get()));
    }

    /** The catalog as this branch sees it: each drink, and its prices here if it already sells it. */
    @PreAuthorize("@authChecker.hasPermissionOrRoot('VIEW_SERVICE')")
    @GetMapping("/forBranch")
    public ResponseList<Map<String, Object>> forBranch() {
        Map<String, BarServiceEntity> mine = mineByCatalog();
        // The branch's hand-made products read once: matching ~9,000 catalog
        // drinks one query at a time made this page fire ~40,000 queries and
        // slowed the whole system (owner, 2026-12-04).
        HandMadeIndex hand = new HandMadeIndex(barServiceRepository.findHandMade(LoggerUser.getBranchUID()));
        List<CatalogItem> all = catalogRepository.findAllSorted();
        Map<String, CatalogItem> byUid = new HashMap<>();
        for (CatalogItem c : all)
            byUid.put(c.getUid(), c);
        List<Map<String, Object>> out = new ArrayList<>();
        for (CatalogItem c : all) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("uid", c.getUid());
            row.put("name", c.getName());
            row.put("flavour", c.getFlavour());
            row.put("size", c.getSize());
            row.put("brand", c.getBrand());
            row.put("drinkType", c.getDrinkType());
            row.put("taste", c.getTaste());
            row.put("displayName", c.displayName());
            row.put("category", c.getCategory());
            row.put("groupUid", c.getGroupUid());
            row.put("unit", c.getUnit());
            row.put("packUnit", c.getPackUnit());
            row.put("unitsPerPack", c.getUnitsPerPack());
            row.put("barcode", c.getBarcode());
            row.put("packBarcode", c.getPackBarcode());
            row.put("qrCode", c.getQrCode());
            row.put("method", c.getMethod());
            row.put("ladder", c.getLadder());
            row.put("cutPieces", c.getCutPieces());
            if (MAPISHI.equals(c.getCategory())) {
                row.put("recipe", c.getRecipe());
                row.put("recipeText", recipeText(c, byUid));
                // The vipimo this branch has not taken yet: the dish waits for them.
                List<String> missing = new ArrayList<>();
                for (RecipePart p : c.getRecipe()) {
                    CatalogItem k = byUid.get(p.getKipimoUid());
                    if (k == null || (mine.get(k.getUid()) == null && hand.find(k) == null))
                        missing.add(k == null ? "?" : k.displayName());
                }
                row.put("missing", missing);
            }
            BarServiceEntity s = mine.get(c.getUid());
            if (s == null)
                s = hand.find(c);
            row.put("added", s != null);
            row.put("serviceUid", s == null ? null : s.getUid());
            row.put("price", s == null ? null : s.getPrice());
            row.put("buyingPrice", s == null ? null : s.getBuyingPrice());
            out.add(row);
        }
        return new ResponseList<>(out);
    }

    @Data
    public static class Pick {
        private String catalogUid;
        /** Selling price of one bottle in this branch. */
        private Integer price;
        /** Buying price of one crate (one bottle without a crate) in this branch. */
        private Integer buyingPrice;
    }

    @Data
    public static class PickRequest {
        private List<Pick> items;
    }

    /**
     * Adds the ticked drinks to this branch with its prices, or changes the
     * prices of ones it already has. Each one stands alone: a refusal (a
     * barcode the branch already uses) is reported and the rest still go in.
     */
    @PreAuthorize("@authChecker.hasPermissionOrRoot('SAVE_SERVICE')")
    @PostMapping("/addToBranch")
    public ResponseList<Map<String, Object>> addToBranch(@RequestBody PickRequest request) {
        if (LoggerUser.getBranchUID() == null)
            return new ResponseList<>("Choose a branch first");
        if (request == null || request.getItems() == null || request.getItems().isEmpty())
            return new ResponseList<>("Chagua kinywaji kimoja au zaidi");

        Map<String, BarServiceEntity> mine = mineByCatalog();
        List<Map<String, Object>> results = new ArrayList<>();
        for (Pick pick : request.getItems()) {
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("catalogUid", pick.getCatalogUid());
            CatalogItem c = pick.getCatalogUid() == null ? null
                    : catalogRepository.findById(pick.getCatalogUid()).filter(x -> Boolean.TRUE.equals(x.getIsActive())).orElse(null);
            if (c == null) {
                r.put("ok", false);
                r.put("message", "Kinywaji hakipo");
                results.add(r);
                continue;
            }
            r.put("name", c.displayName());
            if (KIPIMO.equals(c.getCategory())) {
                BarServiceEntity existing = mine.get(c.getUid());
                if (existing == null)
                    existing = handMade(c);
                addKipimo(c, pick, existing, r);
                // A kipimo taken now is there for the dishes after it in this list.
                if (Boolean.TRUE.equals(r.get("ok")) && r.get("serviceUid") != null)
                    barServiceRepository.findBarServiceByUID((String) r.get("serviceUid"), LoggerUser.getBranchUID())
                            .ifPresent(s -> mine.put(c.getUid(), s));
                results.add(r);
                continue;
            }
            if (MAPISHI.equals(c.getCategory())) {
                BarServiceEntity existing = mine.get(c.getUid());
                if (existing == null)
                    existing = handMade(c);
                addMapishi(c, pick, existing, mine, r);
                results.add(r);
                continue;
            }
            if (PLAIN.contains(c.getCategory())) {
                BarServiceEntity existing = mine.get(c.getUid());
                if (existing == null)
                    existing = handMade(c);
                addPlain(c, pick, existing, r);
                results.add(r);
                continue;
            }
            if (pick.getPrice() == null || pick.getPrice() <= 0 || pick.getBuyingPrice() == null || pick.getBuyingPrice() <= 0) {
                r.put("ok", false);
                r.put("message", "Weka bei ya kuuza na ya kununua");
                results.add(r);
                continue;
            }
            BarServiceEntity existing = mine.get(c.getUid());
            // Already sold here, made by hand before the catalog: take that
            // product over (same barcode, else same name) rather than add a
            // second Castle Lite beside it.
            if (existing == null)
                existing = handMade(c);
            BarServiceDTO dto = new BarServiceDTO();
            dto.setUid(existing == null ? null : existing.getUid());
            dto.setServiceName(existing == null ? c.displayName() : existing.getServiceName());
            dto.setDescription(existing == null || existing.getDescription() == null || existing.getDescription().isBlank()
                ? c.shortDescription() : existing.getDescription());
            dto.setKind("SERVICE");
            dto.setStockSource("SELF");
            dto.setCategory(ProductCategory.valueOf(c.getCategory() == null ? "DRINK" : c.getCategory()).name());
            dto.setUnit(c.getUnit());
            dto.setPackUnit(c.getPackUnit());
            dto.setUnitsPerPack(c.getUnitsPerPack());
            dto.setBarcode(existing == null || existing.getBarcode() == null ? c.getBarcode() : existing.getBarcode());
            dto.setPackBarcode(existing == null || existing.getPackBarcode() == null ? c.getPackBarcode() : existing.getPackBarcode());
            dto.setPrice(pick.getPrice());
            dto.setBuyingPrice(pick.getBuyingPrice());
            dto.setTrackStock(true);
            dto.setUsageType(existing == null ? null : existing.getUsageType());
            Response<BarServiceEntity> saved = barService.saveBarService(dto);
            if (saved.getData() == null) {
                r.put("ok", false);
                r.put("message", saved.getMessage());
            } else {
                BarServiceEntity s = saved.getData();
                boolean changed = false;
                if (!c.getUid().equals(s.getCatalogUid())) {
                    s.setCatalogUid(c.getUid());
                    changed = true;
                }
                // The QR code is not on the product form; it comes from the catalog.
                if (s.getQrCode() == null && c.getQrCode() != null
                        && barServiceRepository.findByBarcode(s.getBranchUid(), c.getQrCode()).stream().allMatch(o -> o.getUid().equals(s.getUid()))) {
                    s.setQrCode(c.getQrCode());
                    changed = true;
                }
                if (changed)
                    barServiceRepository.save(s);
                r.put("ok", true);
                r.put("serviceUid", s.getUid());
                r.put("updated", existing != null);
            }
            results.add(r);
        }
        log.info(LoggerUser.getEmail() + " took " + results.size() + " catalog drink(s) into branch " + LoggerUser.getBranchUID());
        // Mgawanyo: a Huduma just taken sells from its piece where the branch has that malighafi.
        cutService.syncFromCatalog();
        return new ResponseList<>(results);
    }

    /**
     * A Huduma that is not a drink (Mishkaki ya Ngombe, Shisha ya Apple): a
     * service with the branch's selling price only. Where Mgawanyo sends a
     * piece to it, it sells from that piece (see CutService.syncFromCatalog).
     */
    private void addPlain(CatalogItem c, Pick pick, BarServiceEntity existing, Map<String, Object> r) {
        if (pick.getPrice() == null || pick.getPrice() <= 0) {
            r.put("ok", false);
            r.put("message", "Weka bei ya kuuza");
            return;
        }
        BarServiceDTO dto = new BarServiceDTO();
        dto.setUid(existing == null ? null : existing.getUid());
        dto.setServiceName(existing == null ? c.displayName() : existing.getServiceName());
        dto.setDescription(existing == null || existing.getDescription() == null || existing.getDescription().isBlank()
                ? c.shortDescription() : existing.getDescription());
        dto.setKind("SERVICE");
        dto.setCategory(ProductCategory.valueOf(c.getCategory()).name());
        dto.setPrice(pick.getPrice());
        dto.setUsageType(existing == null ? null : existing.getUsageType());
        // An existing one keeps where it takes its stock from; a new one counts none.
        if (existing != null && existing.getStockSourceUid() != null) {
            dto.setStockSource(existing.getStockSourceUid());
            dto.setUnitsPerSale(existing.getUnitsPerSale());
            dto.setSaleUnitName(existing.getSaleUnitName());
            dto.setSaleUnitCount(existing.getSaleUnitCount());
        } else if (existing != null && Boolean.TRUE.equals(existing.getTrackStock())) {
            dto.setStockSource("SELF");
            dto.setBuyingPrice(existing.getBuyingPrice() == null ? 0 : existing.getBuyingPrice());
        } else {
            dto.setStockSource("NONE");
        }
        dto.setBarcode(existing == null || existing.getBarcode() == null ? c.getBarcode() : existing.getBarcode());
        Response<BarServiceEntity> saved = barService.saveBarService(dto);
        if (saved.getData() == null) {
            r.put("ok", false);
            r.put("message", saved.getMessage());
            return;
        }
        BarServiceEntity s = saved.getData();
        if (!c.getUid().equals(s.getCatalogUid())) {
            s.setCatalogUid(c.getUid());
            barServiceRepository.save(s);
        }
        r.put("ok", true);
        r.put("serviceUid", s.getUid());
        r.put("updated", existing != null);
    }

    /**
     * A kipimo into the branch's store: a stock item with the catalog's
     * measures, and for one that is cut, its pieces too. Only the buying
     * price (of one kilo, or of the largest measure) is the branch's own.
     */
    private void addKipimo(CatalogItem c, Pick pick, BarServiceEntity existing, Map<String, Object> r) {
        if (pick.getBuyingPrice() == null || pick.getBuyingPrice() <= 0) {
            r.put("ok", false);
            r.put("message", "Weka bei ya kununua");
            return;
        }
        boolean cut = !"LADDER".equals(c.getMethod());
        BarServiceDTO dto = new BarServiceDTO();
        dto.setUid(existing == null ? null : existing.getUid());
        dto.setServiceName(existing == null ? c.displayName() : existing.getServiceName());
        dto.setDescription(existing == null || existing.getDescription() == null || existing.getDescription().isBlank()
                ? c.shortDescription() : existing.getDescription());
        dto.setKind("STOCK_ITEM");
        dto.setCategory(existing == null || existing.getCategory() == null ? "FOOD" : existing.getCategory());
        // A store item the branch already has keeps its own measures, so the
        // services drawing on it keep taking the right amount per sale.
        List<com.midland.bar.Bar.Dto.LadderLevel> ladder = existing != null && existing.getUnitLadder() != null
                ? com.midland.bar.Bar.Service.UnitLadders.fromJson(existing.getUnitLadder())
                : cut ? new ArrayList<>(com.midland.bar.Bar.Cut.CutService.rawLadder(c.getUnit())) : c.getLadder();
        dto.setUnitLadder(ladder.stream().map(l -> new com.midland.bar.Bar.Dto.LadderLevel(l.getName(), l.getPer(), null)).toList());
        dto.setBarcode(existing == null || existing.getBarcode() == null ? c.getBarcode() : existing.getBarcode());
        dto.setBuyingPrice(pick.getBuyingPrice());
        dto.setTrackStock(true);
        dto.setUsageType(existing == null ? null : existing.getUsageType());
        Response<BarServiceEntity> saved = barService.saveBarService(dto);
        if (saved.getData() == null) {
            r.put("ok", false);
            r.put("message", saved.getMessage());
            return;
        }
        BarServiceEntity s = saved.getData();
        if (!c.getUid().equals(s.getCatalogUid())) {
            s.setCatalogUid(c.getUid());
            barServiceRepository.save(s);
        }
        if (cut && (c.getCutPieces() == null || c.getCutPieces().isEmpty())) {
            cutService.markCutSource(s.getUid());
        } else if (cut) {
            Response<Map<String, Object>> pieces = cutService.setPieces(s.getUid(), c.getCutPieces().stream()
                    .map(p -> new com.midland.bar.Bar.Cut.CutPiece(null, p.getName(), p.getMin(), p.getMax())).toList());
            if (pieces.getData() == null) {
                r.put("ok", false);
                r.put("message", pieces.getMessage());
                return;
            }
        }
        r.put("ok", true);
        r.put("serviceUid", s.getUid());
        r.put("updated", existing != null);
    }

    /**
     * A dish into the branch: a service drawing on the branch's own store
     * items of the dish's vipimo, the first as its main one and the rest as
     * other ingredients. Only the selling price is the branch's.
     */
    private void addMapishi(CatalogItem c, Pick pick, BarServiceEntity existing, Map<String, BarServiceEntity> mine, Map<String, Object> r) {
        if (pick.getPrice() == null || pick.getPrice() <= 0) {
            r.put("ok", false);
            r.put("message", "Weka bei ya kuuza");
            return;
        }
        String branch = LoggerUser.getBranchUID();
        List<BarServiceDTO.IngredientDTO> parts = new ArrayList<>();
        for (RecipePart p : c.getRecipe()) {
            CatalogItem k = catalogRepository.findById(p.getKipimoUid()).filter(x -> Boolean.TRUE.equals(x.getIsActive())).orElse(null);
            BarServiceEntity raw = k == null ? null : mine.get(k.getUid());
            if (raw == null && k != null)
                raw = handMade(k);
            if (raw == null) {
                r.put("ok", false);
                r.put("message", "Chukua kipimo " + (k == null ? "" : k.displayName()) + " kwanza");
                return;
            }
            BarServiceEntity from = raw;
            if (com.midland.bar.Bar.Service.UnitLadders.fromJson(raw.getUnitLadder()).stream().noneMatch(l -> l.getName().equalsIgnoreCase(p.getUnit()))) {
                // A piece of a cut kipimo: its own store item.
                BarServiceEntity rawItem = raw;
                from = barServiceRepository.findCutPieces(raw.getUid(), branch).stream()
                        .filter(x -> com.midland.bar.Bar.Cut.CutService.pieceName(x, rawItem).equalsIgnoreCase(p.getUnit()))
                        .findFirst().orElse(null);
                if (from == null) {
                    r.put("ok", false);
                    r.put("message", raw.getServiceName() + " haina " + p.getUnit() + " - chukua kipimo hicho tena kwenye Huduma");
                    return;
                }
            }
            String unit = com.midland.bar.Bar.Service.UnitLadders.fromJson(from.getUnitLadder()).stream()
                    .map(com.midland.bar.Bar.Dto.LadderLevel::getName)
                    .filter(n -> n.equalsIgnoreCase(p.getUnit())).findFirst().orElse(p.getUnit());
            BarServiceDTO.IngredientDTO in = new BarServiceDTO.IngredientDTO();
            in.setStockItemUid(from.getUid());
            in.setSaleUnitName(unit);
            in.setSaleUnitCount(p.getCount());
            parts.add(in);
        }
        if (parts.isEmpty()) {
            r.put("ok", false);
            r.put("message", "Mapishi haya hayana vipimo");
            return;
        }
        BarServiceDTO dto = new BarServiceDTO();
        dto.setUid(existing == null ? null : existing.getUid());
        dto.setServiceName(existing == null ? c.displayName() : existing.getServiceName());
        dto.setDescription(existing == null || existing.getDescription() == null || existing.getDescription().isBlank()
                ? c.shortDescription() : existing.getDescription());
        dto.setKind("SERVICE");
        dto.setCategory(existing == null || existing.getCategory() == null ? "FOOD" : existing.getCategory());
        dto.setUnit(c.getUnit());
        dto.setBarcode(existing == null || existing.getBarcode() == null ? c.getBarcode() : existing.getBarcode());
        dto.setPrice(pick.getPrice());
        dto.setStockSource(parts.get(0).getStockItemUid());
        dto.setSaleUnitName(parts.get(0).getSaleUnitName());
        dto.setSaleUnitCount(parts.get(0).getSaleUnitCount());
        dto.setExtraIngredients(new ArrayList<>(parts.subList(1, parts.size())));
        dto.setUsageType(existing == null ? null : existing.getUsageType());
        Response<BarServiceEntity> saved = barService.saveBarService(dto);
        if (saved.getData() == null) {
            r.put("ok", false);
            r.put("message", saved.getMessage());
            return;
        }
        BarServiceEntity s = saved.getData();
        if (!c.getUid().equals(s.getCatalogUid())) {
            s.setCatalogUid(c.getUid());
            barServiceRepository.save(s);
        }
        r.put("ok", true);
        r.put("serviceUid", s.getUid());
        r.put("updated", existing != null);
    }

    /** handMade, answered from one read of the branch's products instead of a query per drink. */
    private static final class HandMadeIndex {
        private final Map<String, List<BarServiceEntity>> byCode = new HashMap<>();
        private final Map<String, List<BarServiceEntity>> byName = new HashMap<>();

        HandMadeIndex(List<BarServiceEntity> services) {
            for (BarServiceEntity s : services) {
                for (String code : new String[]{s.getBarcode(), s.getPackBarcode(), s.getQrCode()})
                    if (code != null)
                        byCode.computeIfAbsent(code, k -> new ArrayList<>()).add(s);
                if (s.getServiceName() != null && !"STOCK_ITEM".equals(s.getKind()))
                    byName.computeIfAbsent(s.getServiceName().trim().toLowerCase(), k -> new ArrayList<>()).add(s);
            }
        }

        BarServiceEntity find(CatalogItem c) {
            boolean stockItem = KIPIMO.equals(c.getCategory());
            java.util.function.Predicate<BarServiceEntity> kindOk = s ->
                    (com.midland.bar.Bar.Model.ServiceKind.of(s.getKind()) == com.midland.bar.Bar.Model.ServiceKind.STOCK_ITEM) == stockItem;
            for (String code : new String[]{c.getBarcode(), c.getPackBarcode(), c.getQrCode()}) {
                if (code == null)
                    continue;
                for (BarServiceEntity s : byCode.getOrDefault(code, List.of()))
                    if (kindOk.test(s))
                        return s;
            }
            for (String name : new String[]{c.displayName(), c.getName()}) {
                if (name == null || name.isBlank())
                    continue;
                for (BarServiceEntity s : byName.getOrDefault(name.trim().toLowerCase(), List.of()))
                    if (kindOk.test(s))
                        return s;
            }
            return null;
        }
    }

    private BarServiceEntity handMade(CatalogItem c) {
        String branch = LoggerUser.getBranchUID();
        // A kipimo only takes over a store item, a drink only a product on sale.
        boolean stockItem = KIPIMO.equals(c.getCategory());
        java.util.function.Predicate<BarServiceEntity> kindOk = s ->
                (com.midland.bar.Bar.Model.ServiceKind.of(s.getKind()) == com.midland.bar.Bar.Model.ServiceKind.STOCK_ITEM) == stockItem;
        for (String code : new String[]{c.getBarcode(), c.getPackBarcode(), c.getQrCode()}) {
            if (code == null)
                continue;
            for (BarServiceEntity s : barServiceRepository.findByBarcode(branch, code))
                if (s.getCatalogUid() == null && kindOk.test(s))
                    return s;
        }
        for (String name : new String[]{c.displayName(), c.getName()}) {
            if (name == null || name.isBlank())
                continue;
            for (BarServiceEntity s : barServiceRepository.findByNameIgnoreCase(branch, name.trim().toLowerCase()))
                if (s.getCatalogUid() == null && kindOk.test(s))
                    return s;
        }
        return null;
    }

    private Map<String, BarServiceEntity> mineByCatalog() {
        Map<String, BarServiceEntity> mine = new HashMap<>();
        String branch = LoggerUser.getBranchUID();
        if (branch == null)
            return mine;
        for (BarServiceEntity s : barServiceRepository.findFromCatalog(branch))
            mine.putIfAbsent(s.getCatalogUid(), s);
        return mine;
    }

    /** ROOT, DIRECTOR and ADMIN keep the catalog. */
    private static boolean canEdit() {
        User u = LoggerUser.getUser();
        return u != null && (MainOfficeRoles.seesAllRoles(u) || MainOfficeRoles.isAdmin(u));
    }

    private static String clean(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
