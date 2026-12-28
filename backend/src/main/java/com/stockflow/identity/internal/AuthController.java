package com.stockflow.identity.internal;

import com.stockflow.shared.ApiProblems;
import com.stockflow.shared.ProblemType;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import jakarta.validation.Valid;
import java.time.Duration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/auth")
class AuthController {

    static final String REFRESH_COOKIE = "refresh_token";
    private static final String REFRESH_COOKIE_PATH = "/api/v1/auth";
    private static final String REFRESH_COOKIE_DOC = "Cookie refresh_token (HttpOnly, Secure, SameSite=Strict)";

    private final AuthService service;
    private final JwtProperties properties;

    AuthController(AuthService service, JwtProperties properties) {
        this.service = service;
        this.properties = properties;
    }

    @PostMapping("/login")
    @Operation(summary = "Entrar com e-mail e senha",
            description = "Valida as credenciais e devolve o token de acesso no corpo e a credencial de renovação em cookie.")
    @ApiProblems(value = {ProblemType.VALIDATION_ERROR, ProblemType.UNAUTHORIZED}, roles = {})
    @SecurityRequirements
    @ApiResponse(responseCode = "200", description = "Acesso emitido e credencial de renovação no cookie",
            useReturnTypeSchema = true, headers = @Header(name = "Set-Cookie", description = REFRESH_COOKIE_DOC))
    ResponseEntity<TokenResponse> login(@Valid @RequestBody LoginRequest request) {
        var session = service.login(request.email(), request.password());
        return withRefreshCookie(session);
    }

    @PostMapping("/refresh")
    @Operation(summary = "Renovar a sessão",
            description = "Troca a credencial de renovação do cookie por um novo token de acesso e uma nova credencial.")
    @ApiProblems(value = ProblemType.UNAUTHORIZED, roles = {})
    @SecurityRequirements
    @ApiResponse(responseCode = "200", description = "Novo acesso e nova credencial de renovação no cookie",
            useReturnTypeSchema = true, headers = @Header(name = "Set-Cookie", description = REFRESH_COOKIE_DOC))
    ResponseEntity<TokenResponse> refresh(
            @Parameter(in = ParameterIn.COOKIE, name = REFRESH_COOKIE, description = "Credencial de renovação")
            @CookieValue(name = REFRESH_COOKIE, required = false) String refreshToken) {
        return withRefreshCookie(service.refresh(refreshToken));
    }

    @PostMapping("/logout")
    @Operation(summary = "Encerrar a sessão atual",
            description = "Revoga a credencial de renovação do cookie e remove o cookie. Pode ser repetida sem erro.")
    @ApiResponse(responseCode = "204", description = "Sessão encerrada e cookie removido",
            headers = @Header(name = "Set-Cookie", description = "Cookie da credencial de renovação com Max-Age=0"))
    ResponseEntity<Void> logout(
            @Parameter(in = ParameterIn.COOKIE, name = REFRESH_COOKIE, description = "Credencial de renovação")
            @CookieValue(name = REFRESH_COOKIE, required = false) String refreshToken) {
        service.logout(refreshToken);
        return ResponseEntity.noContent()
                .header(HttpHeaders.SET_COOKIE, refreshCookie("", Duration.ZERO).toString())
                .build();
    }

    private ResponseEntity<TokenResponse> withRefreshCookie(AuthService.Session session) {
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, refreshCookie(session.refreshToken(), properties.refreshTtl()).toString())
                .body(TokenResponse.from(session));
    }

    // path restrito às rotas de auth para o navegador não enviar a credencial às demais
    private static ResponseCookie refreshCookie(String value, Duration maxAge) {
        return ResponseCookie.from(REFRESH_COOKIE, value)
                .httpOnly(true)
                .secure(true)
                .sameSite("Strict")
                .path(REFRESH_COOKIE_PATH)
                .maxAge(maxAge)
                .build();
    }
}
