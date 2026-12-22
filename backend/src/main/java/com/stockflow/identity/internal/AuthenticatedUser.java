package com.stockflow.identity.internal;

import java.util.List;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

public class AuthenticatedUser extends org.springframework.security.core.userdetails.User {

    private final Long id;

    AuthenticatedUser(User user) {
        super(user.getEmail(), user.getPasswordHash(), user.isActive(), true, true, true,
                List.of(new SimpleGrantedAuthority("ROLE_" + user.getRole().name())));
        this.id = user.getId();
    }

    public Long id() {
        return id;
    }
}
