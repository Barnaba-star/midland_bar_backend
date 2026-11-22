package com.midland.bar.Bar.Service;

import com.midland.bar.Bar.Model.BarServiceEntity;
import com.midland.bar.Bar.Model.StaffOrder;
import com.midland.bar.Bar.Model.StaffOrderLine;
import com.midland.bar.Bar.Repository.BarServiceRepository;
import com.midland.bar.Bar.Repository.StaffOrderRepository;
import com.midland.bar.Config.Security.LoggerUser;
import com.midland.bar.Utils.Responses.Response;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.*;

/**
 * "Ripoti" in Oda za wahudumu (owner, 2026-11-22): what a station (the
 * counter, the kitchen...) has given out in a period - the orders it received,
 * item by item, and what they sell for - and what of its items is left in the
 * branch store with its value. There is one store per branch: a station's
 * share is the items that are made / poured there (OrderStation.forItem).
 * A COUNTER login sees the counter; wider roles pick a station (or all).
 */
@Service
@RequiredArgsConstructor
public class StationReportService {

    private final StaffOrderRepository staffOrderRepository;
    private final BarServiceRepository barServiceRepository;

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
        Map<String, long[]> given = new TreeMap<>(String.CASE_INSENSITIVE_ORDER); // name -> [qty, value]
        int orders = 0;
        for (StaffOrder o : staffOrderRepository.findReceivedBetween(branch, range[0], range[1])) {
            String st = o.getStation() == null ? OrderStation.COUNTER : o.getStation();
            if (!stations.contains(st))
                continue;
            orders++;
            for (StaffOrderLine l : o.getLines()) {
                int q = l.getQuantity() == null ? 0 : l.getQuantity();
                long v = (long) q * (l.getUnitPrice() == null ? 0 : l.getUnitPrice());
                int sign = l.getReturnOfSalesUid() == null ? 1 : -1; // brought back to the station
                long[] row = given.computeIfAbsent(l.getServiceName() == null ? "-" : l.getServiceName(), k -> new long[2]);
                row[0] += sign * q;
                row[1] += sign * v;
            }
        }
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

        List<Map<String, Object>> stockRows = new ArrayList<>();
        long units = 0, cost = 0, sell = 0;
        for (BarServiceEntity s : barServiceRepository.findCountable(branch)) {
            if (!stations.contains(OrderStation.forItem(s.getServiceName(), s.getCategory())))
                continue;
            int qty = s.getStockQuantity() == null ? 0 : s.getStockQuantity();
            int perPack = s.getUnitsPerPack() == null || s.getUnitsPerPack() <= 0 ? 1 : s.getUnitsPerPack();
            long c = s.getBuyingPrice() == null ? 0 : Math.round((double) qty * s.getBuyingPrice() / perPack);
            long p = (long) qty * (s.getPrice() == null ? 0 : s.getPrice());
            stockRows.add(row("name", s.getServiceName(), "qty", (long) qty, "costValue", c, "sellValue", p));
            units += qty;
            cost += c;
            sell += p;
        }
        stockRows.sort(Comparator.comparingLong((Map<String, Object> r) -> (long) r.get("sellValue")).reversed());

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("stations", allowed);
        out.put("shown", new ArrayList<>(stations));
        out.put("from", range[0].toLocalDate().toString());
        out.put("to", range[1].minusDays(1).toLocalDate().toString());
        out.put("given", Map.of("orders", orders, "qty", givenQty, "value", givenValue, "lines", givenRows));
        out.put("store", Map.of("qty", units, "costValue", cost, "sellValue", sell, "lines", stockRows));
        return new Response<>(out);
    }

    private static Map<String, Object> row(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2)
            m.put((String) kv[i], kv[i + 1]);
        return m;
    }
}
