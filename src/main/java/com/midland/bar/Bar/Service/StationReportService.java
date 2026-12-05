package com.midland.bar.Bar.Service;

import com.midland.bar.Bar.Model.BarServiceEntity;
import com.midland.bar.Bar.Repository.BarServiceRepository;
import com.midland.bar.Config.Security.LoggerUser;
import com.midland.bar.Utils.Responses.Response;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.*;

/**
 * "Ripoti" in Oda za wahudumu (owner, 2026-11-22): what a station (the
 * counter, the kitchen...) has given out in a period - every sale of its items,
 * through its orders or at the POS, item by item, and what they sold for - and what of its items is left in the
 * branch store with its value. There is one store per branch: a station's
 * share is the items that are made / poured there (OrderStation.forItem).
 * A COUNTER login sees the counter; wider roles pick a station (or all).
 */
@Service
@RequiredArgsConstructor
public class StationReportService {

    private final com.midland.bar.Bar.Repository.BarSalesRepository barSalesRepository;
    private final BarServiceRepository barServiceRepository;
    /** A store keeper's report shows their own store (owner, 2026-12-05). */
    private final com.midland.bar.Bar.StoreLocation.StoreLocationService storeLocationService;

    @Transactional(readOnly = true)
    public Response<Map<String, Object>> report(String filter, String wanted) {
        String branch = LoggerUser.getBranchUIDOrMain();
        String mine = OrderStation.mine();
        List<String> allowed = mine == null ? OrderStation.STATIONS : List.of(mine.split(","));
        Set<String> stations = new LinkedHashSet<>();
        String pick = wanted == null ? "" : wanted.trim().toUpperCase();
        if (!pick.isEmpty() && !"ALL".equals(pick) && allowed.contains(pick))
            stations.add(pick);
        else
            stations.addAll(allowed);

        LocalDateTime[] range = ReportRange.of(filter);
        // Everything sold of the station's items - through its orders or straight at the POS.
        Map<String, long[]> given = new TreeMap<>(String.CASE_INSENSITIVE_ORDER); // name -> [qty, value]
        for (Object[] r : barSalesRepository.soldPerProduct(branch, range[0], range[1])) {
            String name = r[0] == null ? "-" : r[0].toString();
            if (!stations.contains(OrderStation.forItem(name, r[1] == null ? null : r[1].toString())))
                continue;
            long[] row = given.computeIfAbsent(name, k -> new long[2]);
            row[0] += ((Number) r[2]).longValue();
            row[1] += ((Number) r[3]).longValue();
        }
        int orders = given.isEmpty() ? 0 : (int) barSalesRepository.billsSelling(branch, range[0], range[1], given.keySet());
        List<Map<String, Object>> givenRows = new ArrayList<>();
        long givenQty = 0, givenValue = 0;
        for (var e : given.entrySet()) {
            if (e.getValue()[0] == 0 && e.getValue()[1] == 0)
                continue;
            givenRows.add(row("name", e.getKey(), "qty", e.getValue()[0], "value", e.getValue()[1]));
            givenQty += e.getValue()[0];
            givenValue += e.getValue()[1];
        }
        givenRows.sort(Comparator.comparingLong((Map<String, Object> r) -> (long) r.get("value")).reversed());

        // The store is the raw stock (owner, 2026-11-22): rice, flour, meat - not Wali or Pilau.
        // A stock item belongs to the station whose dishes draw on it (recipe), or - drinks that
        // are their own stock - to the station that pours it. Beside it: what it can still make.
        List<BarServiceEntity> products = barServiceRepository.findActiveOfBranch(branch);
        // A keeper (COUNTER, CHEF... given a store) sees what is left in their own store.
        var keeper = storeLocationService.stockOfSignedInKeeper(products);
        Map<String, List<Object[]>> uses = new HashMap<>(); // stock uid -> [dish name, units per sale, station]
        for (BarServiceEntity d : products) {
            if ("STOCK_ITEM".equals(d.getKind()) || d.getStockSourceUid() == null)
                continue;
            String st = OrderStation.forItem(d.getServiceName(), d.getCategory());
            int per = d.getUnitsPerSale() == null || d.getUnitsPerSale() <= 0 ? 1 : d.getUnitsPerSale();
            uses.computeIfAbsent(d.getStockSourceUid(), k -> new ArrayList<>()).add(new Object[]{d.getServiceName(), per, st});
            for (Ingredients.Ingredient i : Ingredients.parse(d.getExtraIngredients()))
                if (i.uid() != null && !i.uid().equals(d.getStockSourceUid()) && i.units() > 0)
                    uses.computeIfAbsent(i.uid(), k -> new ArrayList<>()).add(new Object[]{d.getServiceName(), i.units(), st});
        }
        Map<String, Map<String, Object>> merged = new TreeMap<>(String.CASE_INSENSITIVE_ORDER); // same name = one line
        for (BarServiceEntity s : products) {
            if (!Boolean.TRUE.equals(s.getTrackStock()))
                continue;
            List<Object[]> used = uses.getOrDefault(s.getUid(), List.of());
            boolean ours = used.isEmpty()
                    ? stations.contains(OrderStation.forItem(s.getServiceName(), s.getCategory()))
                    : used.stream().anyMatch(u -> stations.contains((String) u[2]));
            // Whatever sits in a keeper's own store is theirs to see too.
            if (!ours && !(keeper != null && keeper.units().getOrDefault(s.getUid(), 0) > 0))
                continue;
            int qty = keeper != null ? keeper.units().getOrDefault(s.getUid(), 0)
                    : (s.getStockQuantity() == null ? 0 : s.getStockQuantity());
            int perPack = s.getUnitsPerPack() == null || s.getUnitsPerPack() <= 0 ? 1 : s.getUnitsPerPack();
            long c = s.getBuyingPrice() == null ? 0 : Math.round((double) qty * s.getBuyingPrice() / perPack);
            long p = used.isEmpty() ? (long) qty * (s.getPrice() == null ? 0 : s.getPrice()) : 0;
            List<String> makes = new ArrayList<>();
            for (Object[] u : used)
                if (stations.contains((String) u[2]))
                    makes.add(u[0] + " " + (qty > 0 ? qty / (int) u[1] : 0));
            Map<String, Object> r = merged.get(s.getServiceName());
            if (r == null) {
                merged.put(s.getServiceName(), row("name", s.getServiceName(), "qty", (long) qty, "costValue", c, "sellValue", p,
                        "canMake", String.join(" · ", makes), "unitsPerPack", perPack, "packUnit", s.getPackUnit(), "unit", s.getUnit()));
            } else {
                r.put("qty", (long) r.get("qty") + qty);
                r.put("costValue", (long) r.get("costValue") + c);
                r.put("sellValue", (long) r.get("sellValue") + p);
                if (((String) r.get("canMake")).isEmpty())
                    r.put("canMake", String.join(" · ", makes));
            }
        }
        List<Map<String, Object>> stockRows = new ArrayList<>(merged.values());
        long units = 0, cost = 0, sell = 0;
        for (Map<String, Object> r : stockRows) {
            units += (long) r.get("qty");
            cost += (long) r.get("costValue");
            sell += (long) r.get("sellValue");
        }
        // What is left first, by value; finished items at the end.
        stockRows.sort(Comparator.comparing((Map<String, Object> r) -> (long) r.get("qty") <= 0)
                .thenComparing(Comparator.comparingLong((Map<String, Object> r) -> (long) r.get("costValue")).reversed()));

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("stations", allowed);
        out.put("shown", new ArrayList<>(stations));
        out.put("from", range[0].toLocalDate().toString());
        out.put("to", range[1].minusDays(1).toLocalDate().toString());
        out.put("given", Map.of("orders", orders, "qty", givenQty, "value", givenValue, "lines", givenRows));
        out.put("store", Map.of("qty", units, "costValue", cost, "sellValue", sell, "lines", stockRows,
                "stores", keeper == null ? List.of() : keeper.stores()));
        return new Response<>(out);
    }

    private static Map<String, Object> row(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2)
            m.put((String) kv[i], kv[i + 1]);
        return m;
    }
}
