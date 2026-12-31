package com.vekivo.admin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

class AdminControllerPagingTest {

    @Test
    void usersPageSizeIsClampedToTwoHundredAndDefaultsToFifty() {
        assertEquals(200, AdminController.usersPageRequest(0, 500).getPageSize());
        assertEquals(200, AdminController.usersPageRequest(0, 200).getPageSize());
        assertEquals(1, AdminController.usersPageRequest(0, 0).getPageSize());
        assertEquals(50, AdminController.usersPageRequest(null, null).getPageSize());
        assertEquals(0, AdminController.usersPageRequest(-3, null).getPageNumber());
    }

    @Test
    void hugePageNumbersKeepTheOffsetWithinAnInt() {
        assertEquals(Integer.MAX_VALUE / 200,
                AdminController.usersPageRequest(Integer.MAX_VALUE, 200).getPageNumber());
    }

    @Test
    void userFiltersAcceptOnlyKnownValues() {
        assertNull(AdminController.oneOf("status", " ", "ACTIVE", "INACTIVE"));
        assertEquals("ACTIVE", AdminController.oneOf("status", "ACTIVE", "ACTIVE", "INACTIVE"));
        assertThrows(ResponseStatusException.class,
                () -> AdminController.oneOf("status", "DELETED", "ACTIVE", "INACTIVE"));
    }
}
