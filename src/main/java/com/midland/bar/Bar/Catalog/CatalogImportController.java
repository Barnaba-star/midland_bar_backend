package com.midland.bar.Bar.Catalog;

import com.midland.bar.Config.Security.LoggerUser;
import com.midland.bar.Config.Security.MainOfficeRoles;
import com.midland.bar.Uaa.Model.User;
import com.midland.bar.Utils.Responses.Response;
import com.midland.bar.Utils.Responses.ResponseStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

/**
 * Mipangilio > Huduma > "Pakia Excel" (owner, 2026-12-04): a drinks catalog
 * Excel adds its drinks to the main office's Huduma. ROOT, DIRECTOR, ADMIN.
 */
@RestController
@RequestMapping("/catalog")
@RequiredArgsConstructor
public class CatalogImportController {

    private final CatalogImportService importService;

    @PostMapping(value = "/import", consumes = "multipart/form-data")
    public Response<CatalogImportService.Result> importExcel(@RequestParam("file") MultipartFile file) {
        User u = LoggerUser.getUser();
        if (u == null || !(MainOfficeRoles.seesAllRoles(u) || MainOfficeRoles.isAdmin(u)))
            return new Response<>(null, "NOT_ALLOWED", ResponseStatus.WARNING);
        String name = file == null || file.getOriginalFilename() == null ? "" : file.getOriginalFilename().toLowerCase();
        if (file == null || file.isEmpty() || !name.endsWith(".xlsx"))
            return new Response<>(null, "Chagua faili la Excel (.xlsx)", ResponseStatus.WARNING);
        try (var in = file.getInputStream()) {
            return new Response<>(importService.importXlsx(in, LoggerUser.getEmail()));
        } catch (Exception e) {
            return new Response<>(null, e.getMessage() == null ? "Excel haikusomeka" : e.getMessage(), ResponseStatus.WARNING);
        }
    }
}
