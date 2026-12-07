package com.midland.bar.Bar.Cut;

import com.midland.bar.Utils.Responses.Response;
import com.midland.bar.Utils.Responses.ResponseList;
import com.midland.bar.Utils.Responses.ResponsePage;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/** Kugawanya: meat cut and the pieces counted (owner, 2026-11-14) - see CutService. */
@RestController
@RequestMapping("/stockCut")
@RequiredArgsConstructor
public class CutController {
    private final CutService cutService;

    /** The store keeper, the manager and the cook (CUT_STOCK) all cut. */
    @PreAuthorize("@authChecker.hasPermissionOrRoot('SAVE_STORE') or @authChecker.hasPermissionOrRoot('CUT_STOCK') or @authChecker.hasPermissionOrRoot('VIEW_STORE')")
    @GetMapping("/items")
    public ResponseList<Map<String, Object>> items() {
        return cutService.items();
    }

    @PreAuthorize("@authChecker.hasPermissionOrRoot('SAVE_STORE') or @authChecker.hasPermissionOrRoot('CUT_STOCK')")
    @PostMapping("/cut")
    public Response<StockCut> cut(@RequestBody CutService.CutRequest request) {
        return cutService.cut(request);
    }

    @PreAuthorize("@authChecker.hasPermissionOrRoot('SAVE_STORE') or @authChecker.hasPermissionOrRoot('CUT_STOCK') or @authChecker.hasPermissionOrRoot('VIEW_STORE')")
    @GetMapping("/history")
    public ResponsePage<StockCut> history(@RequestParam(required = false) String rawUid,
                                         @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                         @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                         @RequestParam(required = false) Integer page,
                                         @RequestParam(required = false) Integer size) {
        return cutService.history(rawUid, from, to, page, size);
    }

    @Data
    public static class PiecesRequest {
        private String rawUid;
        private List<CutPiece> pieces;
    }

    /** POS > Setting > Huduma > Kipimo: which pieces a stock item is cut into. */
    @PreAuthorize("@authChecker.hasPermissionOrRoot('SAVE_SERVICE')")
    @PostMapping("/pieces")
    public Response<Map<String, Object>> pieces(@RequestBody PiecesRequest request) {
        return cutService.setPieces(request == null ? null : request.getRawUid(), request == null ? null : request.getPieces());
    }

    /** The main office's malighafi a branch picks from in Ongeza malighafi. */
    @PreAuthorize("@authChecker.hasPermissionOrRoot('SAVE_SERVICE') or @authChecker.hasPermissionOrRoot('SAVE_STORE')")
    @GetMapping("/catalog")
    public ResponseList<Map<String, Object>> catalog() {
        return cutService.catalog();
    }

    /** Kugawanya > Ongeza malighafi: a new raw material and its pieces in one step. */
    @PreAuthorize("@authChecker.hasPermissionOrRoot('SAVE_SERVICE') or @authChecker.hasPermissionOrRoot('SAVE_STORE')")
    @PostMapping("/new")
    public Response<Map<String, Object>> create(@RequestBody CutService.NewRequest request) {
        return cutService.create(request);
    }

    /** Huduma > Andika mwenyewe: a food huduma from a malighafi in several vipimo, each priced (owner, 2026-12-07). */
    @PreAuthorize("@authChecker.hasPermissionOrRoot('SAVE_SERVICE')")
    @PostMapping("/food")
    public Response<Map<String, Object>> food(@RequestBody CutService.FoodRequest request) {
        return cutService.food(request);
    }

    @PreAuthorize("@authChecker.hasPermissionOrRoot('SAVE_SERVICE')")
    @PostMapping("/stop/{rawUid}")
    public Response<Map<String, Object>> stop(@PathVariable String rawUid) {
        return cutService.stopCutting(rawUid);
    }
}
