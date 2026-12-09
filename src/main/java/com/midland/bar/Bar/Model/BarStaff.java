package com.midland.bar.Bar.Model;

import com.midland.bar.Utils.TenantEntity;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.annotation.EnumNaming;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDate;

@Entity
@Getter
@Setter
@ToString
@AllArgsConstructor
@NoArgsConstructor
@Table(name = "bar_Staffs", indexes = {
        @Index(
                name = "idx_bar_Staffs_branch",
                columnList = "branch_uid"
        ),
        @Index(
                name = "idx_bar_Staffs_active",
                columnList = "is_active"
        )
}, uniqueConstraints = {
        @UniqueConstraint(name = "uq_bar_staffs_branch_code", columnNames = {"branch_uid", "staff_code"})
})
@jakarta.persistence.EntityListeners(com.midland.bar.Config.Security.PrincipalCache.Evict.class)
public class BarStaff extends TenantEntity {
    @Column(name = "first_name")
    private String firstName;
    @Column(name = "middle_name")
    private String middleName;
    @Column(name = "last_name")
    private String lastName;
    @Column(name = "phone_number")
    private String phoneNumber;
    @Column(name = "date_of_birth")
    private LocalDate dateOfBirth;
    @Column(name = "description")
    private String description;
    @Column(name = "bar_category")
    private String barCategory;
    @Column(name = "gender")
    private String gender;

    /**
     * Their own picture (owner, 2026-11-12): the wallpaper of their Staff Sell
     * screen, and what a customer sees when calling a waiter from a table's QR.
     * A file name in the uploads folder (staff-<uuid>.jpg).
     */
    @Column(name = "photo", length = 80)
    private String photo;

    /**
     * All their pictures, up to five, comma-separated (owner, 2026-11-12): they
     * take turns as the wallpaper. The first is the one customers see (= photo).
     */
    @Column(name = "photos", length = 600)
    private String photos;

    /** Their Instagram / TikTok / Facebook - customers follow them from a bill's QR (owner, 2026-12-07). */
    @Column(name = "instagram", length = 200)
    private String instagram;
    @Column(name = "tiktok", length = 200)
    private String tiktok;
    @Column(name = "facebook", length = 200)
    private String facebook;

    /** What customers call them, shown instead of their real name on the QR windows (owner, 2026-12-07). */
    @Column(name = "nickname", length = 30)
    private String nickname;

    public java.util.List<String> photoList() {
        java.util.List<String> out = new java.util.ArrayList<>();
        if (photos != null)
            for (String p : photos.split(","))
                if (!p.isBlank()) out.add(p.trim());
        if (out.isEmpty() && photo != null && !photo.isBlank())
            out.add(photo);
        return out;
    }

    public void photoList(java.util.List<String> list) {
        photos = list.isEmpty() ? null : String.join(",", list);
        photo = list.isEmpty() ? null : list.get(0);
    }

    /**
     * What the staff member types at Staff Sell to pull up their bills: 001,
     * 002... Given out in order within the branch and never reused, so an old
     * code cannot land a new person's sales on someone who has left.
     */
    @Column(name = "staff_code")
    private String staffCode;

    /**
     * A bodaboda who brings customers (owner, 2026-12-07): not a waiter - no
     * PIN, not in the staff lists, cannot sell - but his code on a bill takes
     * half the waiter's commission, paid by the cashier like any staff.
     */
    @Column(name = "referrer")
    private Boolean referrer;

    /** An agent's own page, /agent/{token} - no password (owner, 2026-12-09). */
    @Column(name = "agent_token", length = 40)
    private String agentToken;

    /** His ID number, when he has one (the name is written as on the ID). */
    @Column(name = "id_number", length = 40)
    private String idNumber;

    /**
     * The login this staff member sells under. Sales are rung up by whoever
     * is logged in, and their commission lands on the staff row linked here -
     * created from the user's own details the first time they sell.
     */
    @Column(name = "user_uid")
    private String userUid;

    /**
     * The staff member's own 4-digit PIN for signing in with their code
     * (code = who, PIN = proof). Stored as a bcrypt hash and never sent out:
     * the code is known to the whole bar, the PIN only to them.
     */
    @JsonIgnore
    @ToString.Exclude
    @Column(name = "pin_hash")
    private String pinHash;

    /** Wrong PINs in a row; at 5 the code is locked for a while. */
    @JsonIgnore
    @Column(name = "pin_failed_attempts")
    private Integer pinFailedAttempts;

    /** Code sign-in refused until then, after too many wrong PINs. */
    @JsonIgnore
    @Column(name = "pin_locked_until")
    private java.time.LocalDateTime pinLockedUntil;

    /**
     * Added with a code and PIN the system chose: at their first code
     * sign-in they pick their own code (from free ones offered) and PIN.
     */
    @Column(name = "must_set_code")
    private Boolean mustSetCode;

    /** The area they serve (VIP, Garden... owner, 2026-12-03): their bills open there with its prices. Null = asked each time. */
    @Column(name = "area_uid")
    private String areaUid;

    /** The PIN the system chose, sent back once when the staff member is added - never stored. */
    @Transient
    private String issuedPin;

    /** For the staff list: whether they can sign in with their code yet. */
    @JsonProperty("hasPin")
    public boolean hasPin() {
        return pinHash != null && !pinHash.isBlank();
    }

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "store_open")
    @JsonIgnoreProperties({"hibernateLazyInitializer", "handler"})
    private StoreOpen storeOpen;

    /**
     * Their own app (owner, 2026-11-14): the secret in the QR code that opens
     * their page - commission, bills - with no sign-in, and that the phone
     * keeps as an app under their name. A new one makes the old QR stop working.
     */
    @com.fasterxml.jackson.annotation.JsonIgnore
    @Column(name = "app_token", length = 48)
    private String appToken;

    /**
     * Zamu (owner, 2026-12-05): "Naanza zamu" sets it, "Namaliza zamu" clears
     * it - customers scanning a table or bill QR see them on duty or off.
     * Null: never used the button (then a bill since yesterday counts, as before).
     */
    @Column(name = "on_duty")
    private Boolean onDuty;

    @Column(name = "duty_changed_at")
    private java.time.LocalDateTime dutyChangedAt;
}
