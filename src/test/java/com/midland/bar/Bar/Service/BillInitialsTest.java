package com.midland.bar.Bar.Service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class BillInitialsTest {

    @Test
    void firstAndLastNameLetters() {
        assertEquals("BC", BarService.initials("Barnaba Christopher"));
        assertEquals("JM", BarService.initials("juma ali mussa"));
        assertEquals("A", BarService.initials("Asha"));
        assertEquals("BC", BarService.initials("barnaba.christopher@gmail.com"));
        assertEquals("B", BarService.initials("  "));
        assertEquals("B", BarService.initials(null));
    }
}
