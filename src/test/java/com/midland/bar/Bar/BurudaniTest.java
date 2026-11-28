package com.midland.bar.Bar;

import com.midland.bar.Bar.Burudani.BurudaniService;
import com.midland.bar.Uaa.Model.User;
import com.midland.bar.Uaa.Repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Burudani TV (owner, 2026-11-27) - local DB sample data, rolled back; no call to the football service. */
@SpringBootTest
@AutoConfigureMockMvc
@org.junit.jupiter.api.Tag("local")
@Transactional
class BurudaniTest {
    @Autowired BurudaniService service;
    @Autowired UserRepository userRepository;
    @Autowired MockMvc mvc;

    @BeforeEach
    void signIn() {
        User user = userRepository.findByUsernameForAuthentication("METHEW@2026");
        assertNotNull(user, "sample user");
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(user, null, List.of()));
    }

    @Test
    void settingsKeepTheKeySecretAndTheTvLinkWorksWithoutLogin() throws Exception {
        Map<String, Object> s = service.save(Map.of("footballKey", "", "leagues", List.of("39", "2", "x", "39"),
                "message", "Karibu Baronix!", "showOffers", true)).getData();
        assertEquals(false, s.get("hasKey"));
        assertEquals(List.of("39", "2"), s.get("leagues"), "bad and repeated ids dropped");
        String token = (String) s.get("tvToken");
        assertEquals(12, token.length());

        Map<String, Object> tv = service.tv(token.toLowerCase()).getData();
        assertEquals("Karibu Baronix!", tv.get("message"));
        assertEquals(false, ((Map<?, ?>) tv.get("football")).get("enabled"), "no football without a key");
        assertNotNull(tv.get("offers"));

        Map<String, Object> withKey = service.save(Map.of("footballKey", "abcdef123456")).getData();
        assertEquals(true, withKey.get("hasKey"));
        assertEquals("3456", withKey.get("keyEnd"));
        assertFalse(withKey.containsValue("abcdef123456"), "the key never comes back");

        String fresh = (String) service.newLink().getData().get("tvToken");
        assertNotEquals(token, fresh);
        assertEquals("TV_NOT_FOUND", service.tv(token).getMessage(), "the old link stops working");

        SecurityContextHolder.clearContext();
        mvc.perform(get("/public/burudani/" + fresh).header("Authorization", "Bearer junk"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.message").value("Karibu Baronix!"));
        // A customer can no longer move their bill to another waiter (owner, 2026-11-28).
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/public/table/ABCDEFGH23456789/moveBill")
                        .contentType("application/json").content("{\"staffUid\":\"x\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("MOVE_OFF"));
    }
}
