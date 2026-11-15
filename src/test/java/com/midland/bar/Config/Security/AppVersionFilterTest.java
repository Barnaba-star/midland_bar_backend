package com.midland.bar.Config.Security;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.junit.jupiter.api.Assertions.*;

class AppVersionFilterTest {
    private final AppVersionFilter filter = new AppVersionFilter("1.0.166");

    private MockHttpServletResponse run(String path, String ua, String version) throws Exception {
        MockHttpServletRequest req = new MockHttpServletRequest("POST", path);
        req.setRequestURI(path);
        if (ua != null) req.addHeader("User-Agent", ua);
        if (version != null) req.addHeader("X-App-Version", version);
        MockHttpServletResponse res = new MockHttpServletResponse();
        filter.doFilter(req, res, new MockFilterChain());
        return res;
    }

    @Test
    void oldAppIsTurnedAway() throws Exception {
        assertEquals(426, run("/authentication/login", "Dart/3.9 (dart:io)", null).getStatus());
        assertEquals(401, run("/bar/staffSell/x", "Dart/3.9 (dart:io)", null).getStatus());
        assertEquals(401, run("/bar/staffSell/x", "Dart/3.9 (dart:io)", "1.0.165").getStatus());
        assertTrue(run("/authentication/login", "Dart/3.9 (dart:io)", null).getContentAsString().contains("baronixtz.com/app"));
    }

    @Test
    void newAppBrowsersAndPublicPass() throws Exception {
        assertEquals(200, run("/bar/staffSell/x", "Dart/3.9 (dart:io)", "1.0.166").getStatus());
        assertEquals(200, run("/bar/staffSell/x", "Dart/3.9 (dart:io)", "1.0.200").getStatus());
        assertEquals(200, run("/bar/staffSell/x", "Mozilla/5.0", null).getStatus());
        assertEquals(200, run("/public/app/latest", "Dart/3.9 (dart:io)", null).getStatus());
        assertTrue(AppVersionFilter.older("1.0.9", "1.0.10"));
        assertFalse(AppVersionFilter.older("1.1.0", "1.0.166"));
    }
}
