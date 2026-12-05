package com.midland.bar.Bar;

import com.midland.bar.Bar.StoreLocation.StoreLocation;
import com.midland.bar.Bar.StoreLocation.StoreLocationService;
import com.midland.bar.Uaa.Model.User;
import com.midland.bar.Uaa.Repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Setting > Store: Main Store is there by itself and stays; others are added, named once, and removed. */
@SpringBootTest
@org.junit.jupiter.api.Tag("local")
@Transactional
class StoreLocationTest {

    @Autowired UserRepository userRepository;
    @Autowired StoreLocationService service;

    @BeforeEach
    void signIn() {
        User user = userRepository.findByUsernameForAuthentication("root@root.com");
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(user, null, List.of()));
    }

    @Test
    void mainStoreByDefaultOthersAddedAndRemoved() {
        List<StoreLocation> first = service.list().getData();
        StoreLocation main = first.get(0);
        assertEquals(StoreLocationService.MAIN, main.getName());
        assertTrue(main.getMainStore());
        assertEquals(first.size(), service.list().getData().size(), "Main Store is made once, not every time");

        StoreLocation bar = service.save(null, Map.of("name", "Stoo ya  Bar", "place", "Nyuma ya kaunta", "keeper", "Juma")).getData();
        assertNotNull(bar);
        assertEquals("Stoo ya Bar", bar.getName());
        assertNull(service.save(null, Map.of("name", "stoo ya bar")).getData(), "same name twice is refused");

        assertNull(service.remove(main.getUid()).getData(), "Main Store cannot be deleted");
        assertEquals(Boolean.TRUE, service.remove(bar.getUid()).getData());
        assertTrue(service.list().getData().stream().noneMatch(s -> s.getUid().equals(bar.getUid())));
    }
}
