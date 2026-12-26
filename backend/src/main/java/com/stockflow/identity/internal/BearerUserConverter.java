package com.stockflow.identity.internal;

import java.util.List;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;

// perfil e status vêm do banco a cada requisição, o token só prova a identidade (adr-0004)
// não é um bean porque os slices de mvc carregam todo converter e não têm o repositório
class BearerUserConverter implements Converter<Jwt, UsernamePasswordAuthenticationToken> {

    private final UserRepository users;

    BearerUserConverter(UserRepository users) {
        this.users = users;
    }

    @Override
    public UsernamePasswordAuthenticationToken convert(Jwt jwt) {
        var user = users.findById(userId(jwt))
                .filter(User::isActive)
                .orElseThrow(() -> new BadCredentialsException("usuário inexistente ou inativo"));
        return UsernamePasswordAuthenticationToken.authenticated(
                new AuthenticatedUser(user.getId(), user.getEmail()),
                null,
                List.of(new SimpleGrantedAuthority("ROLE_" + user.getRole().name())));
    }

    private static Long userId(Jwt jwt) {
        try {
            return Long.valueOf(jwt.getSubject());
        } catch (NumberFormatException ex) {
            throw new BadCredentialsException("identificador de usuário inválido no token", ex);
        }
    }
}
