package com.midland.bar.Bar;

import com.midland.bar.Bar.Service.StaffSellService;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;

import static org.junit.jupiter.api.Assertions.*;

/** A waiter's social links: a username or the platform's own link, nothing else (owner, 2026-12-07). */
class SocialLinkTest {

    private static String link(String raw, String host, String base, String prefix) throws Exception {
        Method m = StaffSellService.class.getDeclaredMethod("socialLink", Object.class, String.class, String.class, String.class);
        m.setAccessible(true);
        try {
            return (String) m.invoke(null, raw, host, base, prefix);
        } catch (java.lang.reflect.InvocationTargetException e) {
            throw (Exception) e.getCause();
        }
    }

    @Test
    void usernamesAndLinksBecomeThePlatformsLinkAndOtherSitesAreRefused() throws Exception {
        assertEquals("https://www.instagram.com/juma.bar", link("@juma.bar", "instagram.com", "https://www.instagram.com/", ""));
        assertEquals("https://www.instagram.com/juma/", link("instagram.com/juma/", "instagram.com", "https://www.instagram.com/", ""));
        assertEquals("https://www.tiktok.com/@juma", link("juma", "tiktok.com", "https://www.tiktok.com/", "@"));
        assertEquals("https://vm.tiktok.com/ZM123/", link("https://vm.tiktok.com/ZM123/", "tiktok.com", "https://www.tiktok.com/", "@"));
        assertEquals("https://www.facebook.com/profile.php?id=1000", link("https://facebook.com/profile.php?id=1000", "facebook.com", "https://www.facebook.com/", ""));
        assertNull(link("  ", "instagram.com", "https://www.instagram.com/", ""));
        assertThrows(IllegalArgumentException.class, () -> link("https://evil.com/instagram.com", "instagram.com", "https://www.instagram.com/", ""));
        assertThrows(IllegalArgumentException.class, () -> link("https://instagram.com.evil.com/x", "instagram.com", "https://www.instagram.com/", ""));
        assertThrows(IllegalArgumentException.class, () -> link("juma <script>", "instagram.com", "https://www.instagram.com/", ""));
    }
}
