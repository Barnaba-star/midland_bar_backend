package com.midland.bar.Bar.StoreLocation;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.midland.bar.Bar.Model.BarServiceEntity;
import com.midland.bar.Bar.Repository.BarServiceRepository;
import com.midland.bar.Bar.Service.ReportRange;
import com.midland.bar.Config.Security.LoggerUser;
import com.midland.bar.Uaa.Model.User;
import com.midland.bar.Utils.Responses.Response;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.*;

/**
 * Makabidhiano ya store (owner, 2026-12-05): in Oda za wahudumu a store
 * keeper sees what the system says their store holds, counts it by eye and
 * sends it; the manager follows them up in Ripoti > Makabidhiano ya Store.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class StoreHandoverService {

    private final StoreLocationService storeLocationService;
    private final StoreHandoverRepository repository;
    private final BarServiceRepository barServiceRepository;
    private final ObjectMapper json;

    private static String branch() {
        return LoggerUser.getBranchUIDOrMain();
    }

    /** The keeper's count sheet: each item of their store and what the system says is there. */
    @Transactional(readOnly = true)
    public Response<Map<String, Object>> sheet() {
        List<BarServiceEntity> items = barServiceRepository.findActiveOfBranch(branch()).stream()
                .filter(s -> Boolean.TRUE.equals(s.getTrackStock())).toList();
        var keeper = storeLocationService.stockOfSignedInKeeper(items);
        if (keeper == null)
            return new Response<>("Hujakabidhiwa store - meneja akukabidhi kwenye Setting > Watumiaji");
        List<Map<String, Object>> lines = new ArrayList<>();
        for (BarServiceEntity s : items) {
            int expected = keeper.units().getOrDefault(s.getUid(), 0);
            if (expected <= 0 && !keeper.placed().contains(s.getUid()))
                continue;
            Map<String, Object> l = new LinkedHashMap<>();
            l.put("serviceUid", s.getUid());
            l.put("name", s.getServiceName());
            l.put("expected", expected);
            l.put("unitsPerPack", s.getUnitsPerPack() == null ? 1 : s.getUnitsPerPack());
            l.put("packUnit", s.getPackUnit());
            l.put("unit", s.getUnit());
            lines.add(l);
        }
        lines.sort(Comparator.comparing(l -> l.get("name").toString(), String.CASE_INSENSITIVE_ORDER));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("stores", keeper.stores());
        out.put("lines", lines);
        return new Response<>(out);
    }

    /** Sent: {counts: {serviceUid: units counted}, note}. Items left out count as not counted. */
    @Transactional
    public Response<StoreHandover> send(Map<String, Object> body) {
        List<BarServiceEntity> items = barServiceRepository.findActiveOfBranch(branch()).stream()
                .filter(s -> Boolean.TRUE.equals(s.getTrackStock())).toList();
        var keeper = storeLocationService.stockOfSignedInKeeper(items);
        if (keeper == null)
            return new Response<>("Hujakabidhiwa store - meneja akukabidhi kwenye Setting > Watumiaji");
        Map<String, Object> counts = body != null && body.get("counts") instanceof Map<?, ?> m
                ? json.convertValue(m, new TypeReference<Map<String, Object>>() {}) : Map.of();
        if (counts.isEmpty())
            return new Response<>("Hesabu angalau bidhaa moja kabla ya kutuma");
        List<Map<String, Object>> lines = new ArrayList<>();
        int shortUnits = 0, overUnits = 0, counted = 0;
        long shortValue = 0;
        for (BarServiceEntity s : items) {
            Object c = counts.get(s.getUid());
            if (c == null)
                continue;
            int got;
            try {
                got = (int) Math.round(Double.parseDouble(c.toString()));
            } catch (NumberFormatException e) {
                return new Response<>("Idadi ya " + s.getServiceName() + " si sahihi");
            }
            if (got < 0)
                return new Response<>("Idadi ya " + s.getServiceName() + " haiwezi kuwa chini ya sifuri");
            int expected = keeper.units().getOrDefault(s.getUid(), 0);
            int diff = got - expected;
            int perPack = s.getUnitsPerPack() == null || s.getUnitsPerPack() < 1 ? 1 : s.getUnitsPerPack();
            long unitCost = s.getBuyingPrice() == null ? 0 : Math.round((double) s.getBuyingPrice() / perPack);
            if (diff < 0) {
                shortUnits += -diff;
                shortValue += unitCost * -diff;
            } else {
                overUnits += diff;
            }
            counted++;
            Map<String, Object> l = new LinkedHashMap<>();
            l.put("serviceUid", s.getUid());
            l.put("name", s.getServiceName());
            l.put("expected", expected);
            l.put("counted", got);
            l.put("diff", diff);
            l.put("unitsPerPack", perPack);
            l.put("packUnit", s.getPackUnit());
            l.put("unitCost", unitCost);
            lines.add(l);
        }
        if (counted == 0)
            return new Response<>("Hesabu angalau bidhaa moja kabla ya kutuma");
        // Short ones first: that is what the manager follows up.
        lines.sort(Comparator.comparingInt(l -> (int) l.get("diff")));
        User user = LoggerUser.getUser();
        StoreHandover h = new StoreHandover();
        h.setUserUid(user.getUid());
        String name = ((user.getFirstName() == null ? "" : user.getFirstName()) + " "
                + (user.getLastName() == null ? "" : user.getLastName())).trim();
        h.setUserName(name.isEmpty() ? user.getUsername() : name);
        h.setStoreNames(String.join(", ", keeper.stores()));
        h.setSentAt(LocalDateTime.now());
        try {
            h.setLines(json.writeValueAsString(lines));
        } catch (Exception e) {
            return new Response<>("Makabidhiano hayakuhifadhiwa - jaribu tena");
        }
        h.setItemsCounted(counted);
        h.setShortUnits(shortUnits);
        h.setShortValue(shortValue);
        h.setOverUnits(overUnits);
        Object note = body.get("note");
        if (note != null && !note.toString().isBlank())
            h.setNote(note.toString().trim().length() > 500 ? note.toString().trim().substring(0, 500) : note.toString().trim());
        StoreHandover saved = repository.save(h);
        log.info("{} sent the store handover of {}: {} items, short {} units ({} Tsh), over {}",
                user.getUsername(), h.getStoreNames(), counted, shortUnits, shortValue, overUnits);
        return new Response<>(saved);
    }

    /** Ripoti > Makabidhiano ya Store: every handover sent in the period, newest first, lines parsed. */
    @Transactional(readOnly = true)
    public Response<List<Map<String, Object>>> list(String filter) {
        LocalDateTime[] range = ReportRange.of(filter);
        List<Map<String, Object>> out = new ArrayList<>();
        for (StoreHandover h : repository.findInBranch(branch(), range[0], range[1])) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("uid", h.getUid());
            m.put("userName", h.getUserName());
            m.put("stores", h.getStoreNames());
            m.put("sentAt", h.getSentAt());
            m.put("itemsCounted", h.getItemsCounted());
            m.put("shortUnits", h.getShortUnits());
            m.put("shortValue", h.getShortValue());
            m.put("overUnits", h.getOverUnits());
            m.put("note", h.getNote());
            try {
                m.put("lines", h.getLines() == null ? List.of() : json.readValue(h.getLines(), new TypeReference<List<Map<String, Object>>>() {}));
            } catch (Exception e) {
                m.put("lines", List.of());
            }
            out.add(m);
        }
        return new Response<>(out);
    }
}
