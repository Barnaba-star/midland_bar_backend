package com.midland.bar.Bar.Projection;

/** A staff member's commission over a range of days, added together. */
public interface StaffCommissionTotalProjection {
    String getStaffUid();
    String getFirstName();
    String getMiddleName();
    String getLastName();
    String getBarCategory();
    String getStaffCode();
    String getPhoneNumber();
    /** Agent's ID number, to show he is genuine (owner, 2026-12-10). */
    String getIdNumber();
    /** An agent (bodaboda, dalali) who brings customers, not a waiter. */
    Boolean getReferrer();
    /** Days in the range with a commission row. */
    Long getDays();
    Long getTotalAmount();
    Long getLossAmount();
    /** Jack Point bonuses inside totalAmount (the rest is commission from sales). */
    Long getBonusAmount();
    Long getPaidAmount();
    /** Net of all the days - below zero means they owe. */
    Long getRemainingAmount();

    default String getStatus() {
        long remaining = getRemainingAmount() == null ? 0 : getRemainingAmount();
        long paid = getPaidAmount() == null ? 0 : getPaidAmount();
        if (remaining < 0) return "OWES";
        if (remaining == 0) return "PAID";
        return paid == 0 ? "NOT PAID" : "PARTIAL";
    }
}
