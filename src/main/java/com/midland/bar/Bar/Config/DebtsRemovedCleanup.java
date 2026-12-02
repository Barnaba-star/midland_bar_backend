package com.midland.bar.Bar.Config;

import com.midland.bar.Bar.Service.DebtService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Madeni were taken out of the system (owner, 2026-12-03) and the owner chose
 * to delete the debts already recorded, for good. On start-up: every debt
 * entry goes, no customer keeps a credit limit, open bills lose a "deni" note
 * and refunds still waiting to go back by deni are turned down.
 *
 * Customers stay - their phone + PIN still carry the loyalty offer. Bills that
 * were paid by deni stay as sales. Idempotent: nothing writes debts any more,
 * so after the first run there is nothing left to do.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DebtsRemovedCleanup implements ApplicationRunner {

    private final JdbcTemplate jdbc;

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (DebtService.ENABLED)
            return;
        try {
            int entries = jdbc.update("DELETE FROM debt_entries");
            int limits = jdbc.update("UPDATE debt_customers SET credit_limit = 0 WHERE credit_limit <> 0");
            int notes = jdbc.update("""
                    UPDATE sales_opened SET payment_note_method = NULL, payment_note_payer = NULL, payment_note_ref = NULL,
                           payment_note_customer_uid = NULL, payment_note_by = NULL, payment_note_at = NULL
                    WHERE payment_note_method = 'deni' AND payment_status <> 'PAID'
                    """);
            int refunds = jdbc.update("""
                    UPDATE bill_refunds SET status = 'REJECTED', decided_by = 'system', decided_by_name = 'Mfumo',
                           decided_at = NOW(), decision_note = 'Madeni yameondolewa kwenye mfumo'
                    WHERE method = 'deni' AND status = 'PENDING'
                    """);
            if (entries + limits + notes + refunds > 0)
                log.info("Madeni removed: deleted {} debt entries, cleared {} credit limits, {} deni notes, turned down {} deni refunds",
                        entries, limits, notes, refunds);
        } catch (Exception e) {
            log.warn("Removing the old debts failed: {}", e.getMessage());
        }
    }
}
