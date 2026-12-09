package com.djstudio.service;

import static org.junit.jupiter.api.Assertions.*;
import com.djstudio.domain.Models.Role;
import java.util.Set;
import org.junit.jupiter.api.Test;

class RoomAccessPolicyTest {
    @Test void listenerCannotPerformHostOrAdminActions() {
        assertFalse(RoomAccessPolicy.allows(Role.LISTENER, Set.of(Role.HOST, Role.CO_DJ)));
        assertFalse(RoomAccessPolicy.allows(Role.LISTENER, Set.of(Role.ADMIN)));
    }

    @Test void roomRolesAndAdminReceiveOnlyTheirRequiredPermissions() {
        assertTrue(RoomAccessPolicy.allows(Role.HOST, Set.of(Role.HOST)));
        assertTrue(RoomAccessPolicy.allows(Role.CO_DJ, Set.of(Role.HOST, Role.CO_DJ)));
        assertTrue(RoomAccessPolicy.allows(Role.ADMIN, Set.of(Role.HOST, Role.CO_DJ)));
        assertFalse(RoomAccessPolicy.allows(Role.CO_DJ, Set.of(Role.ADMIN)));
    }
}
