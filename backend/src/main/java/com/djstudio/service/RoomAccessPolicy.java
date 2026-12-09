package com.djstudio.service;

import com.djstudio.domain.Models.Role;
import java.util.Set;

/** Shared room-role policy so controller checks stay explicit and unit-testable. */
public final class RoomAccessPolicy {
    private RoomAccessPolicy() {}

    public static boolean allows(Role actual, Set<Role> required) {
        return actual == Role.ADMIN || required.contains(actual);
    }
}
