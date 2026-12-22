package com.midland.bar.Bar.Service;

import com.midland.bar.Bar.Model.WorkShift;
import com.midland.bar.Utils.Responses.Response;
import com.midland.bar.Utils.Responses.ResponseList;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Shifts were taken out of BaronixTZ (owner, 2026-12-22): selling, paying and
 * payouts no longer wait for anyone to open a shift, and the cash-up counts
 * from the login's last cash-up. What is left here only keeps apps that are
 * not yet updated working: they still ask for the shift, so they are always
 * told it is open, and opening or closing one does nothing.
 */
@Service
public class WorkShiftService {

    public Response<Map<String, Object>> current() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("state", WorkShift.OPEN);
        body.put("shift", alwaysOpen());
        body.put("others", new ArrayList<>());
        return new Response<>(body);
    }

    public Response<WorkShift> open() {
        return new Response<>(alwaysOpen());
    }

    /** An old app closing its shift goes on to the cash-up, which now needs no closed shift. */
    public Response<WorkShift> close() {
        WorkShift s = alwaysOpen();
        s.setClosedAt(LocalDateTime.now());
        s.setStatus(WorkShift.CLOSED);
        return new Response<>(s);
    }

    public ResponseList<Map<String, Object>> list(String filter) {
        return new ResponseList<>(new ArrayList<>());
    }

    /**
     * Where a staff member's "paid so far" counts from: the bar's night, so a
     * sale at 01:00 still sits with the evening before.
     */
    public static LocalDateTime staffDayStart() {
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime midnight = LocalDate.now().atStartOfDay();
        LocalDateTime twelveHours = now.minusHours(12);
        return twelveHours.isBefore(midnight) ? twelveHours : midnight;
    }

    private static WorkShift alwaysOpen() {
        WorkShift s = new WorkShift();
        s.setOpenedAt(staffDayStart());
        s.setStatus(WorkShift.OPEN);
        return s;
    }
}
