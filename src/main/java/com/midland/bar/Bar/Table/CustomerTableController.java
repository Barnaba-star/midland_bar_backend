package com.midland.bar.Bar.Table;

import com.midland.bar.Utils.Responses.Response;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * The customers' window behind a table's QR card. Open to anyone (no JWT -
 * see WebSecurityConfiguration "/public/**"); the table token is the key.
 */
@RestController
@RequestMapping("/public/table")
@RequiredArgsConstructor
public class CustomerTableController {

    private final BarTableService tableService;
    private final TableActionsService actions;
    private final com.midland.bar.Bar.Burudani.Quiz.QuizService quiz;

    /** Burudani > Chemsha Bongo from the QR window (owner, 2026-11-28). */
    @GetMapping("/{token}/burudani")
    public Response<Map<String, Object>> burudani(@PathVariable String token) {
        return quiz.view(token);
    }

    @PostMapping("/{token}/burudani/join")
    public Response<Map<String, Object>> burudaniJoin(@PathVariable String token, @RequestBody Map<String, String> body) {
        return quiz.join(token, body == null ? null : body.get("name"));
    }

    @PostMapping("/{token}/burudani/answer")
    public Response<Map<String, Object>> burudaniAnswer(@PathVariable String token, @RequestBody Map<String, Object> body) {
        Object c = body == null ? null : body.get("choice");
        return quiz.answer(token, body == null ? null : String.valueOf(body.get("questionUid")),
                c instanceof Number n ? n.intValue() : null);
    }

    @GetMapping("/{token}")
    public Response<Map<String, Object>> view(@PathVariable String token) {
        return tableService.customerView(token);
    }

    /** {kind: WAITER | BILL} - the bar sees it at once. */
    @PostMapping("/{token}/call")
    public Response<Map<String, Object>> call(@PathVariable String token, @RequestBody(required = false) Map<String, String> body) {
        return actions.call(token, body == null ? null : body.get("kind"), body == null ? null : body.get("staffUid"));
    }

    /** {kind, message, rating?, name?, phone?} - to the branch's CEO / manager. */
    /** A bill's own QR: {staffUid} - hand the bill to another waiter on duty (owner, 2026-11-21). */
    @GetMapping("/{token}/moveTargets")
    public Response<java.util.List<Map<String, Object>>> moveTargets(@PathVariable String token) {
        // Turned off (owner, 2026-11-28): a customer could move the bill away to run without paying.
        // Waiters, the cashier and the manager still move bills inside the system (Hamisha bill).
        return new Response<>("MOVE_OFF");
    }

    @PostMapping("/{token}/moveBill")
    public Response<Map<String, Object>> moveBill(@PathVariable String token, @RequestBody Map<String, String> body) {
        // Turned off (owner, 2026-11-28) - see moveTargets.
        return new Response<>("MOVE_OFF");
    }

    /** A bill's own window (its QR): the copy of that bill; ask=true tells its waiter. */
    @GetMapping("/{token}/myBill")
    public Response<Map<String, Object>> myBill(@PathVariable String token, @RequestParam(defaultValue = "false") boolean ask) {
        return actions.myBill(token, ask);
    }

    /** A copy of the customer's bill by its number (MK-1). */
    @PostMapping("/{token}/bill")
    public Response<Map<String, Object>> bill(@PathVariable String token, @RequestBody Map<String, String> body) {
        return actions.billCopy(token, body == null ? null : body.get("code"));
    }

    @PostMapping("/{token}/feedback")
    public Response<Map<String, Object>> feedback(@PathVariable String token, @RequestBody Map<String, Object> body) {
        return actions.feedback(token, body);
    }

    /** {phone, pin} - the customer's ofa and visits (Ofa za Wateja). */
    @PostMapping("/{token}/card")
    public Response<Map<String, Object>> card(@PathVariable String token, @RequestBody Map<String, String> body) {
        return actions.card(token, body);
    }

    /** {items: [{uid, qty}], note?} - waits for someone at the bar to take it. */
    @PostMapping("/{token}/order")
    public Response<Map<String, Object>> order(@PathVariable String token, @RequestBody Map<String, Object> body) {
        return actions.placeOrder(token, body);
    }

    /** The table's orders tonight and its waiter. */
    @GetMapping("/{token}/orders")
    public Response<Map<String, Object>> orders(@PathVariable String token) {
        return actions.tableOrders(token);
    }

    /** {method, name, ref, amount} - paid the bar's own number; the cashier checks. */
    @PostMapping("/{token}/paid")
    public Response<Map<String, Object>> paid(@PathVariable String token, @RequestBody Map<String, Object> body) {
        return actions.paid(token, body);
    }

    /** {method, name, ref, amount} - a thank-you for the waiter, sent to the bar's own number (owner, 2026-12-15). */
    @PostMapping("/{token}/asante")
    public Response<Map<String, Object>> asante(@PathVariable String token, @RequestBody Map<String, Object> body) {
        return actions.asante(token, body);
    }

    /** The customer's "Nimelipa": still with the cashier, confirmed, or turned down (and why). */
    @GetMapping("/{token}/paid/{claim}")
    public Response<Map<String, Object>> paidStatus(@PathVariable String token, @PathVariable String claim) {
        return actions.paidStatus(token, claim);
    }
}
