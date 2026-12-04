package com.midland.bar.Bar.Catalog;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.io.InputStream;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Drinks from an Excel catalog into Mipangilio > Huduma (owner, 2026-12-04).
 *
 * Columns read by their header (Beverage_Master_Catalog layout): Product_Name,
 * Brand, Category, Variant_Flavour, Taste_Description, Volume, Packaging_Type,
 * Units_Per_Package, Stock_Unit, Barcode. Category "Juice" goes to the Juisi
 * group, everything else to Vinywaji; Category itself becomes the Aina.
 *
 * One catalog drink per name + volume: the crate row gives the pack, a single
 * bottle row adds nothing new. The owner's naming rule: the same drink in
 * several volumes is told apart in its name - 2 volumes Kubwa / Ndogo,
 * 3 Kubwa / Kati / Ndogo, more: Kubwa, Kati (shown "Kati 1L", "Kati 500ml"...), Ndogo.
 * A drink already in the catalog (same name and volume, or same barcode) is
 * left as it is, so a later Excel only adds what is new.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CatalogImportService {

    private final CatalogItemRepository catalogRepository;
    private final CatalogGroupRepository groupRepository;
    private final JdbcTemplate jdbc;

    public record Result(int rows, int added, int skipped) {}

    private static final Pattern VOLUME = Pattern.compile("(?i)^\\s*(\\d+(?:[.,]\\d+)?)\\s*(ml|cl|l|ltr|lita|litre|liter)\\s*$");
    private static final Pattern TRAILING_VOLUME = Pattern.compile("(?i)\\s+\\d+(?:[.,]\\d+)?\\s*(ml|cl|l|ltr)$");

    private static final class Drink {
        String base, size, brand, type, flavour, taste, unit, packUnit, barcode, label;
        Integer perPack;
        Double ml;
        boolean juice;
    }

    @Transactional
    public Result importXlsx(InputStream in, String by) throws IOException {
        List<Map<String, String>> rows = Xlsx.read(in);
        if (!rows.isEmpty() && !rows.get(0).containsKey("product_name"))
            throw new IOException("Excel haina column ya Product_Name");

        // One drink per name + volume, crate rows first so their pack wins.
        Map<String, Drink> byKey = new LinkedHashMap<>();
        for (Map<String, String> r : rows) {
            String base = baseName(r.get("product_name"));
            if (base.isEmpty())
                continue;
            String size = size(r.get("volume"));
            String key = base.toLowerCase(Locale.ROOT) + "|" + (size == null ? "" : size.toLowerCase(Locale.ROOT));
            Drink d = byKey.get(key);
            int per = number(r.get("units_per_package"));
            if (d == null) {
                d = new Drink();
                d.base = base;
                d.size = size;
                d.ml = ml(size);
                d.brand = cut(r.get("brand"), 80);
                d.type = cut(r.get("category"), 60);
                d.juice = "juice".equalsIgnoreCase(nz(r.get("category")).trim());
                String flavour = nz(r.get("variant_flavour")).trim();
                d.flavour = flavour.isEmpty() || base.toLowerCase(Locale.ROOT).contains(flavour.toLowerCase(Locale.ROOT))
                        ? null : cut(flavour, 80);
                d.taste = cut(r.get("taste_description"), 500);
                d.unit = unit(r.get("stock_unit"));
                d.barcode = cut(r.get("barcode"), 64);
                // The Excel's own Kubwa / Kati / Ndogo, when it has a Size_Label column.
                String label = nz(r.get("size_label")).trim();
                d.label = label.isEmpty() ? null : cut(label, 20);
                byKey.put(key, d);
            }
            if (per > 1 && d.perPack == null) {
                d.perPack = per;
                d.packUnit = pack(r.get("packaging_type"), r.get("purchase_unit"));
            }
            if (d.barcode == null)
                d.barcode = cut(r.get("barcode"), 64);
        }

        // The naming rule, per drink name.
        Map<String, List<Drink>> byBase = new LinkedHashMap<>();
        for (Drink d : byKey.values())
            byBase.computeIfAbsent(d.base.toLowerCase(Locale.ROOT), k -> new ArrayList<>()).add(d);

        String drinkGroup = groupOf("DRINK"), juiceGroup = groupOf("JUICE");
        Set<String> have = new HashSet<>();
        Set<String> haveCodes = new HashSet<>();
        for (CatalogItem c : catalogRepository.findAll()) {
            if (!Boolean.TRUE.equals(c.getIsActive()))
                continue;
            have.add(nameKey(c.getName(), c.getSize()));
            // The same drink under another size word ("Safari Lager Kubwa" vs "Kati") is still there.
            have.add(drinkKey(c.getName(), c.getSize()));
            if (c.getBarcode() != null)
                haveCodes.add(c.getBarcode());
        }

        List<CatalogItem> add = new ArrayList<>();
        int skipped = 0;
        for (List<Drink> same : byBase.values()) {
            same.sort(Comparator.comparing((Drink d) -> d.ml == null ? -1 : d.ml).reversed());
            int n = same.size();
            for (int i = 0; i < n; i++) {
                Drink d = same.get(i);
                String name = cut(d.base + (d.label != null ? " " + d.label : suffix(i, n, d.size)), 120);
                if (have.contains(nameKey(name, d.size)) || have.contains(drinkKey(d.base, d.size))
                        || (d.barcode != null && haveCodes.contains(d.barcode))) {
                    skipped++;
                    continue;
                }
                have.add(nameKey(name, d.size));
                have.add(drinkKey(d.base, d.size));
                if (d.barcode != null)
                    haveCodes.add(d.barcode);
                CatalogItem c = new CatalogItem();
                c.setName(name);
                c.setFlavour(d.flavour);
                c.setSize(d.size);
                c.setBrand(d.brand);
                c.setDrinkType(d.type);
                c.setTaste(d.taste);
                c.setCategory(d.juice ? "JUICE" : "DRINK");
                c.setGroupUid(d.juice && juiceGroup != null ? juiceGroup : drinkGroup);
                c.setUnit(d.unit);
                c.setPackUnit(d.perPack == null ? null : d.packUnit);
                c.setUnitsPerPack(d.perPack == null ? 1 : d.perPack);
                c.setBarcode(d.barcode);
                c.setCreatedBy(by);
                add.add(c);
            }
        }
        catalogRepository.saveAll(add);
        log.info("{} uploaded a drinks Excel: {} rows, {} drinks added, {} already there", by, rows.size(), add.size(), skipped);
        return new Result(rows.size(), add.size(), skipped);
    }

    /**
     * Every drink of the Vinywaji kind out of the catalog, for good (owner,
     * 2026-12-04). Branches keep the products they already sell; those simply
     * stop pointing at the catalog, so a new catalog drink of the same name or
     * barcode takes them over instead of standing beside them.
     */
    @Transactional
    public int deleteAllDrinks() {
        jdbc.update("UPDATE bar_services SET catalog_uid = NULL WHERE catalog_uid IN (SELECT uid FROM drink_catalog WHERE category = 'DRINK')");
        return jdbc.update("DELETE FROM drink_catalog WHERE category = 'DRINK'");
    }

    static String suffix(int i, int n, String size) {
        if (n <= 1)
            return "";
        if (i == 0)
            return " Kubwa";
        if (i == n - 1)
            return " Ndogo";
        // The volume follows the name wherever it shows (displayName), so the
        // middle ones read "Coca-Cola Kati 1L", "Coca-Cola Kati 500ml".
        return size == null && n > 3 ? " Kati " + i : " Kati";
    }

    /** A drink by its name without the size word, and its volume in ml - the same drink whatever it is called. */
    static String drinkKey(String name, String size) {
        Double ml = ml(size);
        return "drink|" + baseName(name).toLowerCase(Locale.ROOT) + "|" + (ml == null ? nz(size).trim().toLowerCase(Locale.ROOT) : String.valueOf(ml.intValue()));
    }

    private static final Pattern SIZE_WORD = Pattern.compile("(?i)\\s+(kubwa|kati|ndogo)(\\s+\\d+)?$");
    private static final Pattern PAREN_TAIL = Pattern.compile("\\s*\\([^)]*\\)\\s*$");

    /** "Safari Lager Lager" -> "Safari Lager"; "Real Tropical 200ml" -> "Real Tropical"; "Safari Lager Kati (500ml)" -> "Safari Lager". */
    static String baseName(String raw) {
        String s = nz(raw).trim().replaceAll("\\s+", " ");
        s = PAREN_TAIL.matcher(s).replaceAll("").trim();
        s = TRAILING_VOLUME.matcher(s).replaceAll("").trim();
        s = SIZE_WORD.matcher(s).replaceAll("").trim();
        String[] w = s.split(" ");
        if (w.length >= 2 && w[w.length - 1].equalsIgnoreCase(w[w.length - 2]))
            s = s.substring(0, s.length() - w[w.length - 1].length()).trim();
        return s;
    }

    static String size(String raw) {
        String s = nz(raw).trim();
        Matcher m = VOLUME.matcher(s);
        return m.matches() ? s.replace(" ", "") : null;
    }

    static Double ml(String size) {
        if (size == null)
            return null;
        Matcher m = VOLUME.matcher(size);
        if (!m.matches())
            return null;
        double v = Double.parseDouble(m.group(1).replace(',', '.'));
        String u = m.group(2).toLowerCase(Locale.ROOT);
        return u.equals("ml") ? v : u.equals("cl") ? v * 10 : v * 1000;
    }

    private static String unit(String raw) {
        String s = nz(raw).trim();
        if (s.isEmpty())
            return "Chupa";
        int slash = s.indexOf('/');
        return cut(slash > 0 ? s.substring(0, slash) : s, 40);
    }

    private static String pack(String type, String purchase) {
        String s = nz(type).trim().isEmpty() ? nz(purchase).trim() : nz(type).trim();
        if (s.equalsIgnoreCase("katon") || s.equalsIgnoreCase("katoni"))
            return "Katoni";
        if (s.equalsIgnoreCase("kifungashio") || s.isEmpty())
            return "Katoni";
        return cut(s, 40);
    }

    private String groupOf(String base) {
        return groupRepository.findAllSorted().stream()
                .filter(g -> Boolean.TRUE.equals(g.getIsActive()) && base.equals(g.getBaseCategory()))
                .map(CatalogGroup::getUid).findFirst().orElse(null);
    }

    private static String nameKey(String name, String size) {
        return nz(name).trim().toLowerCase(Locale.ROOT) + "|" + nz(size).trim().toLowerCase(Locale.ROOT);
    }

    private static int number(String s) {
        try {
            return (int) Double.parseDouble(nz(s).trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static String cut(String s, int max) {
        String t = nz(s).trim();
        if (t.isEmpty())
            return null;
        return t.length() > max ? t.substring(0, max) : t;
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }
}
