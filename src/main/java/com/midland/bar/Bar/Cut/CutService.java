package com.midland.bar.Bar.Cut;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.midland.bar.Bar.Dto.BarServiceDTO;
import com.midland.bar.Bar.Dto.LadderLevel;
import com.midland.bar.Bar.Model.BarServiceEntity;
import com.midland.bar.Bar.Model.ServiceKind;
import com.midland.bar.Bar.Repository.BarServiceRepository;
import com.midland.bar.Bar.Service.BarService;
import com.midland.bar.Bar.Service.CashUpService;
import com.midland.bar.Bar.Service.UnitLadders;
import com.midland.bar.Config.Security.LoggerUser;
import com.midland.bar.Utils.MoneyLock;
import com.midland.bar.Utils.Responses.Response;
import com.midland.bar.Utils.Responses.ResponseList;
import com.midland.bar.Utils.Responses.ResponsePage;
import jakarta.transaction.Transactional;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

/**
 * Cut and counted (owner, 2026-11-14). Meat is bought by the kilo but sold as
 * mishkaki, portions and pande, and how many come from a kilo depends on the
 * hand that cuts it. So instead of a fixed "1 kilo = 50 pieces", the cook cuts
 * a weight, counts what came out and records it here: the weight leaves the
 * raw stock, the counted pieces go into theirs, and sales take from those.
 * Items with a fixed ladder keep working as before - both ways stand.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CutService {
    private static final ObjectMapper JSON = new ObjectMapper();

    private final BarServiceRepository barServiceRepository;
    private final StockCutRepository stockCutRepository;
    private final BarService barService;
    private final MoneyLock moneyLock;
    private final com.midland.bar.Bar.Catalog.CatalogItemRepository catalogRepository;

    /** The ladder of a raw item bought in [unit]: grams under a kilo, else just the unit. */
    public static List<LadderLevel> rawLadder(String unit) {
        String u = unit == null || unit.isBlank() ? "Kilo" : unit.trim();
        String l = u.toLowerCase();
        if (l.equals("kilo") || l.equals("kg") || l.equals("kilogramu") || l.equals("kilogram"))
            return List.of(new LadderLevel("Gramu", 1, null), new LadderLevel(u, 1000, null));
        if (l.equals("lita") || l.equals("litre") || l.equals("liter"))
            return List.of(new LadderLevel("Mililita", 1, null), new LadderLevel(u, 1000, null));
        return List.of(new LadderLevel(u, 1, null));
    }

    // ---------------------------------------------------------------- setup

    /**
     * Makes [raw] a cut item with these pieces. A piece with a uid (or the
     * name of one it already has) is kept and only its range changes; a new
     * name becomes a new stock item. Pieces left out are not removed - a
     * piece may still have stock - they just stay as they are.
     */
    @Transactional
    public Response<Map<String, Object>> setPieces(String rawUid, List<CutPiece> pieces) {
        String branch = LoggerUser.getBranchUID();
        BarServiceEntity raw = rawUid == null ? null : barServiceRepository.findBarServiceByUID(rawUid, branch)
                .filter(s -> Boolean.TRUE.equals(s.getIsActive()) && ServiceKind.of(s.getKind()) == ServiceKind.STOCK_ITEM)
                .orElse(null);
        if (raw == null)
            return new Response<>("Kipimo hakipo");
        List<CutPiece> wanted = new ArrayList<>();
        Set<String> names = new HashSet<>();
        Map<String, BarServiceEntity> services = new HashMap<>();
        for (CutPiece p : pieces == null ? List.<CutPiece>of() : pieces) {
            String name = p == null || p.getName() == null ? "" : p.getName().trim();
            BarServiceEntity sold = null;
            if (p != null && p.getServiceUid() != null && !p.getServiceUid().isBlank()) {
                sold = barServiceRepository.findBarServiceByUID(p.getServiceUid(), branch)
                        .filter(s -> Boolean.TRUE.equals(s.getIsActive()) && ServiceKind.of(s.getKind()) == ServiceKind.SERVICE)
                        .orElse(null);
                if (sold == null)
                    return new Response<>("Huduma uliyochagua haipo");
                if (name.isEmpty())
                    name = sold.getServiceName();
            }
            if (name.isEmpty())
                continue;
            if (!names.add(name.toLowerCase()))
                return new Response<>(name + " imeandikwa mara mbili");
            Integer min = p.getMin() == null || p.getMin() <= 0 ? null : p.getMin();
            Integer max = p.getMax() == null || p.getMax() <= 0 ? null : p.getMax();
            if (min != null && max != null && min > max)
                return new Response<>(name + ": makadirio ya chini ni makubwa kuliko ya juu");
            wanted.add(new CutPiece(p.getUid(), name, min, max, sold == null ? null : sold.getUid()));
            if (sold != null)
                services.put(name.toLowerCase(), sold);
        }
        if (wanted.isEmpty())
            return new Response<>("Andika angalau aina moja ya kipande, mfano Mshikaki");

        List<BarServiceEntity> have = barServiceRepository.findCutPieces(raw.getUid(), branch);
        for (CutPiece p : wanted) {
            BarServiceEntity piece = have.stream()
                    .filter(h -> h.getUid().equals(p.getUid()) || pieceName(h, raw).equalsIgnoreCase(p.getName()))
                    .findFirst().orElse(null);
            if (piece == null) {
                BarServiceDTO dto = new BarServiceDTO();
                dto.setKind("STOCK_ITEM");
                dto.setCategory(raw.getCategory() == null ? "FOOD" : raw.getCategory());
                dto.setServiceName(p.getName() + " (" + raw.getServiceName() + ")");
                dto.setDescription(raw.getServiceName());
                dto.setUnit(p.getName());
                dto.setBuyingPrice(0);
                dto.setUnitLadder(List.of(new LadderLevel(p.getName(), 1, null)));
                Response<BarServiceEntity> saved = barService.saveBarService(dto);
                if (saved.getData() == null)
                    return new Response<>(p.getName() + ": " + saved.getMessage());
                piece = saved.getData();
            }
            piece.setCutFromUid(raw.getUid());
            piece.setCutMin(p.getMin());
            piece.setCutMax(p.getMax());
            BarServiceEntity sold = services.get(p.getName().toLowerCase());
            if (sold != null) {
                // The service now sells from this piece, one a sale. Stock it
                // counted itself moves into the piece so nothing is lost.
                if (Boolean.TRUE.equals(sold.getTrackStock()) && sold.getStockQuantity() != null && sold.getStockQuantity() > 0
                        && !piece.getUid().equals(sold.getStockSourceUid())) {
                    piece.setStockQuantity(qty(piece) + sold.getStockQuantity());
                    sold.setStockQuantity(0);
                }
                sold.setTrackStock(false);
                sold.setStockSourceUid(piece.getUid());
                sold.setUnitsPerSale(1);
                sold.setSaleUnitName(null);
                sold.setSaleUnitCount(null);
                sold.setPackUnit(null);
                sold.setUnitsPerPack(1);
                sold.setBuyingPrice(null);
                sold.update();
                barServiceRepository.save(sold);
            }
            barServiceRepository.save(piece);
        }
        raw.setCutSource(true);
        raw.update();
        barServiceRepository.save(raw);
        log.info("{} set {} piece(s) for {}", LoggerUser.getEmail(), wanted.size(), raw.getServiceName());
        return new Response<>(view(raw));
    }

    @Data
    public static class NewRequest {
        /** Mahindi ya Bisi, Embe, Nyama ya Ngombe. */
        private String name;
        /** What it is bought in: Kilo, Lita, Mfuko, Kipande. */
        private String unit;
        /** Price of one unit (one kilo); 0 when not known yet. */
        private Integer buyingPrice;
        /** FOOD, JUICE, DRINK...; FOOD when left out. */
        private String category;
        private List<CutPiece> pieces;
        /** Picked from the main office's malighafi (Mipangilio > Catalog > Kipimo, Kukata): name and unit come from there. */
        private String catalogUid;
    }

    /**
     * The main office's malighafi (catalog vipimo that are cut) for a branch to
     * pick in Ongeza malighafi (owner, 2026-12-03), with whether it has it.
     */
    public ResponseList<Map<String, Object>> catalog() {
        String branch = LoggerUser.getBranchUID();
        if (branch == null)
            return new ResponseList<>("Choose a branch first");
        Set<String> have = new HashSet<>();
        for (BarServiceEntity s : barServiceRepository.findFromCatalog(branch))
            if (Boolean.TRUE.equals(s.getCutSource()))
                have.add(s.getCatalogUid());
        List<Map<String, Object>> out = new ArrayList<>();
        for (com.midland.bar.Bar.Catalog.CatalogItem c : catalogRepository.findAllSorted()) {
            if (!"KIPIMO".equals(c.getCategory()) || "LADDER".equals(c.getMethod()))
                continue;
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("uid", c.getUid());
            m.put("name", c.displayName());
            m.put("unit", c.getUnit() == null ? "Kilo" : c.getUnit());
            m.put("added", have.contains(c.getUid()));
            out.add(m);
        }
        return new ResponseList<>(out);
    }

    /** A stock item cut with no pieces yet: it waits in Kugawanya for its Huduma. */
    @Transactional
    public void markCutSource(String uid) {
        barServiceRepository.findBarServiceByUID(uid, LoggerUser.getBranchUID()).ifPresent(raw -> {
            raw.setCutSource(true);
            raw.update();
            barServiceRepository.save(raw);
        });
    }

    /**
     * Ongeza malighafi ya kugawanya (owner, 2026-12-03): from Kugawanya itself,
     * a raw material (and, if given, what it is split into) - Mahindi ya Bisi
     * (Kilo) into Bakuli, Embe (Kilo) into Glasi. A stock item of that name
     * already in the branch is used instead of a second one.
     */
    @Transactional
    public Response<Map<String, Object>> create(NewRequest req) {
        String branch = LoggerUser.getBranchUID();
        if (branch == null)
            return new Response<>("Choose a branch first");
        com.midland.bar.Bar.Catalog.CatalogItem fromCatalog = null;
        if (req != null && req.getCatalogUid() != null && !req.getCatalogUid().isBlank()) {
            fromCatalog = catalogRepository.findById(req.getCatalogUid())
                    .filter(c -> Boolean.TRUE.equals(c.getIsActive()) && "KIPIMO".equals(c.getCategory()))
                    .orElse(null);
            if (fromCatalog == null)
                return new Response<>("Malighafi hii haipo kwenye Mipangilio");
            req.setName(fromCatalog.displayName());
            req.setUnit(fromCatalog.getUnit() == null ? "Kilo" : fromCatalog.getUnit());
        }
        String name = req == null || req.getName() == null ? "" : req.getName().trim();
        if (name.isEmpty())
            return new Response<>("Andika jina la malighafi, mfano Mahindi ya Bisi");
        if (name.length() > 120)
            return new Response<>("Jina ni refu mno");
        String unit = req.getUnit() == null || req.getUnit().isBlank() ? "Kilo" : req.getUnit().trim();
        if (unit.length() > 40)
            return new Response<>("Kipimo cha kununulia ni kirefu mno");
        if (req.getBuyingPrice() != null && req.getBuyingPrice() < 0)
            return new Response<>("Bei ya kununua haiwezi kuwa hasi");
        String category = "FOOD";
        if (req.getCategory() != null && !req.getCategory().isBlank()) {
            try {
                category = com.midland.bar.Bar.Model.ProductCategory.valueOf(req.getCategory().trim().toUpperCase()).name();
            } catch (IllegalArgumentException e) {
                return new Response<>("Aina hii haijulikani: " + req.getCategory());
            }
        }

        final String catalogUid = fromCatalog == null ? null : fromCatalog.getUid();
        BarServiceEntity raw = catalogUid == null ? null : barServiceRepository.findFromCatalog(branch).stream()
                .filter(s -> catalogUid.equals(s.getCatalogUid())).findFirst().orElse(null);
        if (raw == null)
            raw = barServiceRepository.findStockItemByName(branch, name).stream().findFirst().orElse(null);
        if (raw == null) {
            BarServiceDTO dto = new BarServiceDTO();
            dto.setKind("STOCK_ITEM");
            dto.setCategory(category);
            dto.setServiceName(name);
            dto.setUnit(unit);
            dto.setBuyingPrice(req.getBuyingPrice() == null ? 0 : req.getBuyingPrice());
            dto.setUnitLadder(rawLadder(unit));
            Response<BarServiceEntity> saved = barService.saveBarService(dto);
            if (saved.getData() == null)
                return new Response<>(saved.getMessage());
            raw = saved.getData();
        }
        if (catalogUid != null && !catalogUid.equals(raw.getCatalogUid())) {
            raw.setCatalogUid(catalogUid);
            barServiceRepository.save(raw);
        }
        if (fromCatalog != null && !"LADDER".equals(fromCatalog.getMethod()) && !fromCatalog.getCutPieces().isEmpty()) {
            raw.setCutSource(true);
            barServiceRepository.save(raw);
            syncFromCatalog();
            return new Response<>(view(barServiceRepository.findBarServiceByUID(raw.getUid(), branch).orElse(raw)));
        }
        boolean anyPiece = req.getPieces() != null && req.getPieces().stream().anyMatch(p -> p != null
                && ((p.getName() != null && !p.getName().isBlank()) || (p.getServiceUid() != null && !p.getServiceUid().isBlank())));
        if (anyPiece)
            return setPieces(raw.getUid(), req.getPieces());
        // Registered from Simamia Store with no pieces yet: it waits in
        // Kugawanya, where its Huduma are picked (owner, 2026-12-03).
        raw.setCutSource(true);
        raw.update();
        barServiceRepository.save(raw);
        return new Response<>(view(raw));
    }

    @Data
    public static class FoodRequest {
        /** The huduma as the customer sees it: Nyama ya Mbuzi. */
        private String name;
        /** The kundi's aina (FOOD when left out). */
        private String category;
        /** The malighafi it is made from: picked from Mipangilio (catalogUid) or typed (malighafiName). */
        private String malighafiCatalogUid;
        private String malighafiName;
        private String unit;
        /** Every kipimo it is sold in, each with its price: Mshikaki 2,000, Portion 6,000, Nusu 15,000. */
        private List<Vipimo> vipimo;
    }

    @Data
    public static class Vipimo {
        private String name;
        private Integer price;
    }

    /**
     * POS > Setting > Huduma > Andika mwenyewe (owner, 2026-12-07): one huduma
     * of food made from a malighafi and sold in several vipimo - Nyama ya Mbuzi
     * by Mshikaki, Portion, Nusu and Robo, each at its own price. The malighafi
     * comes into the branch store if it is not there, each kipimo becomes a
     * piece of it, and each piece's huduma ("Nyama ya Mbuzi Mshikaki") sells
     * from that piece, one a sale.
     */
    @Transactional
    public Response<Map<String, Object>> food(FoodRequest req) {
        if (LoggerUser.getBranchUID() == null)
            return new Response<>("Choose a branch first");
        String name = req == null || req.getName() == null ? "" : req.getName().trim();
        if (name.isEmpty())
            return new Response<>("Andika jina la huduma, mfano Nyama ya Mbuzi");
        if (name.length() > 80)
            return new Response<>("Jina ni refu mno");
        List<Vipimo> vipimo = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (Vipimo v : req.getVipimo() == null ? List.<Vipimo>of() : req.getVipimo()) {
            String k = v == null || v.getName() == null ? "" : v.getName().trim();
            if (k.isEmpty())
                continue;
            if (!seen.add(k.toLowerCase()))
                return new Response<>(k + " imechaguliwa mara mbili");
            if (v.getPrice() == null || v.getPrice() <= 0)
                return new Response<>("Weka bei ya " + k);
            vipimo.add(v);
        }
        if (vipimo.isEmpty())
            return new Response<>("Chagua angalau kipimo kimoja, mfano Mshikaki");
        boolean fromCatalog = req.getMalighafiCatalogUid() != null && !req.getMalighafiCatalogUid().isBlank();
        if (!fromCatalog && (req.getMalighafiName() == null || req.getMalighafiName().isBlank()))
            return new Response<>("Chagua malighafi yake, mfano Nyama ya Mbuzi");

        NewRequest raw = new NewRequest();
        raw.setCatalogUid(fromCatalog ? req.getMalighafiCatalogUid() : null);
        raw.setName(req.getMalighafiName());
        raw.setUnit(req.getUnit());
        raw.setCategory(req.getCategory());
        Response<Map<String, Object>> made = create(raw);
        if (made.getData() == null)
            return made;
        String rawUid = (String) made.getData().get("uid");

        String category = barServiceRepository
                .findBarServiceByUID(rawUid, LoggerUser.getBranchUID()).map(BarServiceEntity::getCategory).orElse("FOOD");
        if (req.getCategory() != null && !req.getCategory().isBlank())
            category = req.getCategory().trim().toUpperCase();
        List<CutPiece> pieces = new ArrayList<>();
        for (Vipimo v : vipimo) {
            BarServiceDTO dto = new BarServiceDTO();
            dto.setKind("SERVICE");
            dto.setCategory(category);
            dto.setServiceName(name + " " + v.getName().trim());
            dto.setDescription(name);
            dto.setPrice(v.getPrice());
            dto.setStockSource("NONE");
            Response<BarServiceEntity> saved = barService.saveBarService(dto);
            if (saved.getData() == null) {
                org.springframework.transaction.interceptor.TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
                return new Response<>(v.getName().trim() + ": " + saved.getMessage());
            }
            pieces.add(new CutPiece(null, v.getName().trim(), null, null, saved.getData().getUid()));
        }
        Response<Map<String, Object>> done = setPieces(rawUid, pieces);
        if (done.getData() == null)
            org.springframework.transaction.interceptor.TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
        log.info("{} added {} ({} vipimo) from {}", LoggerUser.getEmail(), name, vipimo.size(), made.getData().get("name"));
        return done;
    }

    /** Back to an ordinary stock item; its pieces stay as stock items of their own. */
    @Transactional
    public Response<Map<String, Object>> stopCutting(String rawUid) {
        String branch = LoggerUser.getBranchUID();
        BarServiceEntity raw = barServiceRepository.findBarServiceByUID(rawUid, branch).orElse(null);
        if (raw == null)
            return new Response<>("Kipimo hakipo");
        raw.setCutSource(false);
        barServiceRepository.save(raw);
        for (BarServiceEntity p : barServiceRepository.findCutPieces(raw.getUid(), branch)) {
            p.setCutFromUid(null);
            barServiceRepository.save(p);
        }
        return new Response<>(view(raw));
    }

    // ---------------------------------------------------------------- Mgawanyo

    /**
     * Mipangilio > Mgawanyo (owner, 2026-12-03): the main office says how each
     * malighafi is split and which Huduma each piece goes to. A branch's
     * malighafi taken from there follows it by itself - new pieces appear,
     * ranges change, and the branch's own service of that Huduma sells from
     * the piece. Pieces the branch added itself stay as they are.
     */
    public void syncFromCatalog() {
        String branch = LoggerUser.getBranchUID();
        if (branch == null)
            return;
        Map<String, com.midland.bar.Bar.Catalog.CatalogItem> cut = new HashMap<>();
        for (com.midland.bar.Bar.Catalog.CatalogItem c : catalogRepository.findAllSorted())
            if ("KIPIMO".equals(c.getCategory()) && !"LADDER".equals(c.getMethod()) && !c.getCutPieces().isEmpty())
                cut.put(c.getUid(), c);
        if (cut.isEmpty())
            return;
        List<BarServiceEntity> mine = barServiceRepository.findFromCatalog(branch);
        Map<String, BarServiceEntity> servicesByCatalog = new HashMap<>();
        for (BarServiceEntity s : mine)
            if (ServiceKind.of(s.getKind()) == ServiceKind.SERVICE)
                servicesByCatalog.putIfAbsent(s.getCatalogUid(), s);
        for (BarServiceEntity raw : mine) {
            if (ServiceKind.of(raw.getKind()) != ServiceKind.STOCK_ITEM || raw.getCutFromUid() != null)
                continue;
            com.midland.bar.Bar.Catalog.CatalogItem c = cut.get(raw.getCatalogUid());
            if (c == null)
                continue;
            try {
                syncOne(raw, c, servicesByCatalog);
            } catch (Exception e) {
                log.warn("Mgawanyo of {} not applied: {}", raw.getServiceName(), e.getMessage());
            }
        }
    }

    private void syncOne(BarServiceEntity raw, com.midland.bar.Bar.Catalog.CatalogItem c, Map<String, BarServiceEntity> servicesByCatalog) {
        List<BarServiceEntity> have = barServiceRepository.findCutPieces(raw.getUid(), raw.getBranchUid());
        List<CutPiece> wanted = new ArrayList<>();
        boolean needed = !Boolean.TRUE.equals(raw.getCutSource());
        for (CutPiece cp : c.getCutPieces()) {
            if (cp == null || cp.getName() == null || cp.getName().isBlank())
                continue;
            BarServiceEntity piece = have.stream().filter(h -> pieceName(h, raw).equalsIgnoreCase(cp.getName().trim())).findFirst().orElse(null);
            BarServiceEntity sold = cp.getServiceCatalogUid() == null ? null : servicesByCatalog.get(cp.getServiceCatalogUid());
            if (piece == null
                    || !java.util.Objects.equals(piece.getCutMin(), cp.getMin())
                    || !java.util.Objects.equals(piece.getCutMax(), cp.getMax())
                    || (sold != null && !piece.getUid().equals(sold.getStockSourceUid())))
                needed = true;
            wanted.add(new CutPiece(piece == null ? null : piece.getUid(), cp.getName().trim(), cp.getMin(), cp.getMax(),
                    sold == null ? null : sold.getUid()));
        }
        if (needed && !wanted.isEmpty())
            setPieces(raw.getUid(), wanted);
    }

    // ---------------------------------------------------------------- read

    /** Every cut item of the branch with its pieces and what is on hand. */
    public ResponseList<Map<String, Object>> items() {
        String branch = LoggerUser.getBranchUID();
        if (branch == null)
            return new ResponseList<>("Choose a branch first");
        syncFromCatalog();
        List<Map<String, Object>> out = new ArrayList<>();
        // Every malighafi in the store shows here by itself (owner, 2026-12-03);
        // one with no pieces yet waits for its Huduma to be picked.
        for (BarServiceEntity raw : barServiceRepository.findRawMaterials(branch))
            out.add(view(raw));
        return new ResponseList<>(out);
    }

    private Map<String, Object> view(BarServiceEntity raw) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("uid", raw.getUid());
        m.put("name", raw.getServiceName());
        m.put("code", raw.getServiceCode());
        m.put("cutSource", Boolean.TRUE.equals(raw.getCutSource()));
        List<LadderLevel> ladder = UnitLadders.fromJson(raw.getUnitLadder());
        m.put("ladder", ladder);
        m.put("unit", raw.getUnit());
        m.put("packUnit", raw.getPackUnit());
        m.put("unitsPerPack", perPack(raw));
        m.put("stock", qty(raw));
        m.put("stockText", amountText(ladder, qty(raw)));
        m.put("buyingPrice", raw.getBuyingPrice());
        List<Map<String, Object>> pieces = new ArrayList<>();
        for (BarServiceEntity p : barServiceRepository.findCutPieces(raw.getUid(), raw.getBranchUid())) {
            Map<String, Object> pm = new LinkedHashMap<>();
            pm.put("uid", p.getUid());
            pm.put("name", pieceName(p, raw));
            pm.put("serviceName", p.getServiceName());
            pm.put("stock", qty(p));
            pm.put("min", p.getCutMin());
            pm.put("max", p.getCutMax());
            pm.put("cost", p.getBuyingPrice());
            // The Huduma selling from this piece: Uji wa Ulezi.
            pm.put("services", barServiceRepository.findDrawingOn(p.getUid(), raw.getBranchUid()).stream()
                    .map(x -> Map.of("uid", x.getUid(), "name", x.getServiceName() == null ? "" : x.getServiceName()))
                    .toList());
            pieces.add(pm);
        }
        m.put("pieces", pieces);
        return m;
    }

    public ResponsePage<StockCut> history(String rawUid, LocalDate from, LocalDate to, Integer page, Integer size) {
        LocalDate t = to == null ? LocalDate.now() : to;
        LocalDate f = from == null ? t.minusDays(30) : from;
        return new ResponsePage<>(stockCutRepository.findInBranch(LoggerUser.getBranchUID(),
                rawUid == null || rawUid.isBlank() ? null : rawUid,
                f.atStartOfDay(), t.plusDays(1).atStartOfDay(),
                PageRequest.of(page == null ? 0 : page, size == null ? 20 : size)));
    }

    // ---------------------------------------------------------------- cut

    @Data
    public static class CutRequest {
        private String rawUid;
        /** Taken off the raw stock, in its smallest measure (grams). */
        private Integer unitsUsed;
        private List<Count> pieces;
        private String note;
    }

    @Data
    public static class Count {
        private String uid;
        private Integer count;
    }

    /**
     * Records one cut: the weight leaves the raw stock, each counted piece goes
     * into its own, and the weight's cost is spread over the pieces so the
     * profit on each sale stays right. Rows are locked raw first, then the
     * pieces in uid order, so two cuts at once cannot lose a count.
     */
    @Transactional
    public Response<StockCut> cut(CutRequest req) {
        String branch = LoggerUser.getBranchUID();
        if (branch == null)
            return new Response<>("Choose a branch first");
        if (req == null || req.getRawUid() == null)
            return new Response<>("Chagua kinachokatwa");
        moneyLock.hold(LoggerUser.getBranchUIDOrMain()); // before any row lock - see MoneyLock
        BarServiceEntity raw = barServiceRepository.findForUpdate(req.getRawUid(), branch)
                .filter(s -> Boolean.TRUE.equals(s.getIsActive()) && Boolean.TRUE.equals(s.getCutSource()))
                .orElse(null);
        if (raw == null)
            return new Response<>("Chagua kwanza vipande vya malighafi hii (Vipande > Chagua kutoka Huduma)");
        int used = req.getUnitsUsed() == null ? 0 : req.getUnitsUsed();
        List<LadderLevel> ladder = UnitLadders.fromJson(raw.getUnitLadder());
        int before = qty(raw);
        if (used <= 0)
            return new Response<>("Andika kiasi kilichokatwa");
        if (used > before)
            return new Response<>("Store ina " + amountText(ladder, before) + " tu za " + raw.getServiceName()
                    + " - ongeza stock kwanza");

        Map<String, Integer> counts = new TreeMap<>();
        for (Count c : req.getPieces() == null ? List.<Count>of() : req.getPieces())
            if (c != null && c.getUid() != null && c.getCount() != null && c.getCount() > 0)
                counts.merge(c.getUid(), c.getCount(), Integer::sum);
        if (counts.isEmpty())
            return new Response<>("Andika idadi ya vipande vilivyopatikana");

        List<BarServiceEntity> pieces = new ArrayList<>();
        for (String uid : counts.keySet()) {
            BarServiceEntity p = barServiceRepository.findForUpdate(uid, branch)
                    .filter(s -> Boolean.TRUE.equals(s.getIsActive()) && raw.getUid().equals(s.getCutFromUid()))
                    .orElse(null);
            if (p == null)
                return new Response<>("Kipande kimoja si cha " + raw.getServiceName());
            pieces.add(p);
        }

        int total = counts.values().stream().mapToInt(Integer::intValue).sum();
        int rawPer = perPack(raw);
        long cost = Math.round((double) used * (raw.getBuyingPrice() == null ? 0 : raw.getBuyingPrice()) / rawPer);
        double buyUnits = (double) used / rawPer;

        raw.setStockQuantity(before - used);
        raw.update();
        barServiceRepository.save(raw);

        List<Map<String, Object>> lines = new ArrayList<>();
        boolean byWeight = pieces.stream().allMatch(p -> p.getCutMin() != null && p.getCutMax() != null);
        double weightSum = byWeight ? pieces.stream().mapToDouble(p -> counts.get(p.getUid()) / mid(p)).sum() : 0;
        double lowNeed = 0, highNeed = 0;
        boolean judged = true;
        for (BarServiceEntity p : pieces) {
            int count = counts.get(p.getUid());
            int pBefore = qty(p);
            // Cost spread by weight when every piece has its usual number per
            // kilo (a pande carries more meat than a mshikaki), else by count.
            double share = byWeight
                    ? cost * (count / mid(p)) / weightSum
                    : total == 0 ? 0 : (double) cost * count / total;
            double oldValue = (double) Math.max(pBefore, 0) * (p.getBuyingPrice() == null ? 0 : p.getBuyingPrice()) / perPack(p);
            int after = pBefore + count;
            int unitCost = (int) Math.round((oldValue + share) / Math.max(Math.max(pBefore, 0) + count, 1));
            p.setStockQuantity(after);
            p.setBuyingPrice(unitCost * perPack(p));
            p.update();
            barServiceRepository.save(p);

            Map<String, Object> line = new LinkedHashMap<>();
            line.put("uid", p.getUid());
            line.put("name", pieceName(p, raw));
            line.put("count", count);
            line.put("before", pBefore);
            line.put("after", after);
            line.put("cost", Math.round(share));
            // The weight these pieces would have needed at the usual rate: a
            // cut is off when the weight really used is outside that.
            if (p.getCutMin() != null && p.getCutMax() != null) {
                lowNeed += (double) count / p.getCutMax();
                highNeed += (double) count / p.getCutMin();
            } else {
                judged = false;
            }
            line.put("min", p.getCutMin());
            line.put("max", p.getCutMax());
            lines.add(line);
        }

        // e.g. 10 kilo gave 40 mishkaki at 8-10 a kilo: 4-5 kilo worth - off.
        boolean off = judged && (buyUnits < lowNeed * 0.999 || buyUnits > highNeed * 1.001);

        StockCut c = new StockCut();
        c.setRawUid(raw.getUid());
        c.setRawName(raw.getServiceName());
        c.setUnitsUsed(used);
        c.setUsedText(amountText(ladder, used));
        c.setRawBefore(before);
        c.setRawAfter(before - used);
        c.setCostValue(cost);
        try {
            c.setPiecesJson(JSON.writeValueAsString(lines));
        } catch (Exception e) {
            c.setPiecesJson("[]");
        }
        c.setOffRange(off);
        if (judged) {
            c.setUsualLow(Math.round(lowNeed * 100) / 100.0);
            c.setUsualHigh(Math.round(highNeed * 100) / 100.0);
        }
        c.setNote(req.getNote() == null || req.getNote().isBlank() ? null : req.getNote().trim());
        c.setCutBy(LoggerUser.getEmail());
        c.setCutByName(CashUpService.nameOf(LoggerUser.getUser()));
        c.setCutAt(LocalDateTime.now());
        StockCut saved = stockCutRepository.save(c);
        log.info("{} cut {} of {} into {} piece(s)", LoggerUser.getEmail(), c.getUsedText(), raw.getServiceName(), total);
        return new Response<>(saved);
    }

    // ---------------------------------------------------------------- helpers

    /** "Mshikaki" for "Mshikaki (Nyama ya ng'ombe)"; the unit is the piece's own name. */
    public static String pieceName(BarServiceEntity piece, BarServiceEntity raw) {
        if (piece.getUnit() != null && !piece.getUnit().isBlank())
            return piece.getUnit();
        String n = piece.getServiceName() == null ? "" : piece.getServiceName();
        String tail = " (" + raw.getServiceName() + ")";
        return n.endsWith(tail) ? n.substring(0, n.length() - tail.length()) : n;
    }

    /** Usual pieces per buying unit, the middle of its range. */
    private static double mid(BarServiceEntity p) {
        return Math.max((p.getCutMin() + p.getCutMax()) / 2.0, 0.0001);
    }

    private static int qty(BarServiceEntity s) {
        return s.getStockQuantity() == null ? 0 : s.getStockQuantity();
    }

    private static int perPack(BarServiceEntity s) {
        return s.getUnitsPerPack() == null || s.getUnitsPerPack() < 1 ? 1 : s.getUnitsPerPack();
    }

    /** 2500 grams -> "2 Kilo + 500 Gramu". */
    static String amountText(List<LadderLevel> ladder, int units) {
        if (ladder == null || ladder.isEmpty())
            return String.valueOf(units);
        List<String> parts = new ArrayList<>();
        int left = Math.abs(units);
        for (int i = ladder.size() - 1; i >= 0; i--) {
            LadderLevel l = ladder.get(i);
            int base = l.getBase() == null || l.getBase() < 1 ? 1 : l.getBase();
            int n = left / base;
            left -= n * base;
            if (n > 0)
                parts.add(n + " " + l.getName());
        }
        if (parts.isEmpty())
            return "0 " + ladder.get(ladder.size() - 1).getName();
        return (units < 0 ? "-" : "") + String.join(" + ", parts);
    }
}
