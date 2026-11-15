package com.midland.bar.Config.Security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * Old BaronixTZ apps are turned away (owner, 2026-11-16): an app older than
 * APP_MIN_VERSION (default 1.0.166) - or one that does not say its version,
 * as every app before 1.0.166 - is told to download the new one. Only the
 * phone app is checked (its User-Agent is Dart's); browsers and the website
 * are never touched, nor /public/** (customers' windows, app download).
 * Sign-in answers 426 with the message (the old login screen shows it); any
 * other call answers 401, which sends the old app to its login screen while
 * its offline sales stay queued on the phone for the new app to send.
 */
@Slf4j
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 5)
public class AppVersionFilter extends OncePerRequestFilter {
    static final String MESSAGE = "Toleo lako la BaronixTZ ni la zamani. Pakua jipya: www.baronixtz.com/app";

    private final String minVersion;

    public AppVersionFilter(@Value("${APP_MIN_VERSION:1.0.166}") String minVersion) {
        this.minVersion = minVersion == null ? "" : minVersion.trim();
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI();
        if (minVersion.isEmpty() || "OPTIONS".equalsIgnoreCase(request.getMethod())) return true;
        if (path == null || path.equals("/") || path.startsWith("/public/") || path.startsWith("/actuator")) return true;
        String ua = request.getHeader("User-Agent");
        return ua == null || !ua.startsWith("Dart/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String v = request.getHeader("X-App-Version");
        if (v != null && !older(v.trim(), minVersion)) {
            chain.doFilter(request, response);
            return;
        }
        boolean login = request.getRequestURI().startsWith("/authentication/");
        response.setStatus(login ? 426 : 401);
        response.setContentType("application/json");
        response.setCharacterEncoding("UTF-8");
        response.getWriter().write("{\"status\":" + (login ? 426 : 401)
                + ",\"code\":\"APP_UPDATE_REQUIRED\",\"message\":\"" + MESSAGE + "\"}");
    }

    /** 1.0.9 is older than 1.0.10 - number by number. */
    static boolean older(String version, String min) {
        String[] a = version.split("\\."), b = min.split("\\.");
        for (int i = 0; i < Math.max(a.length, b.length); i++) {
            int x = i < a.length ? num(a[i]) : 0, y = i < b.length ? num(b[i]) : 0;
            if (x != y) return x < y;
        }
        return false;
    }

    private static int num(String s) {
        try {
            return Integer.parseInt(s.replaceAll("[^0-9]", ""));
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
