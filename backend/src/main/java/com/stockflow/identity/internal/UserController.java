package com.stockflow.identity.internal;

import com.stockflow.identity.CurrentUser;
import com.stockflow.shared.PageResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.validation.Valid;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.SortDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

@RestController
@RequestMapping("/api/v1/users")
class UserController {

    private final UserService service;
    private final CurrentUser currentUser;

    UserController(UserService service, CurrentUser currentUser) {
        this.service = service;
        this.currentUser = currentUser;
    }

    @PostMapping
    @Operation(summary = "Cadastrar usuário")
    @ApiResponse(responseCode = "201", description = "Usuário cadastrado e ativo", useReturnTypeSchema = true)
    ResponseEntity<UserResponse> create(@Valid @RequestBody CreateUserRequest request) {
        var user = service.create(request);
        var location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}")
                .buildAndExpand(user.id())
                .toUri();
        return ResponseEntity.created(location).body(user);
    }

    @GetMapping
    @Operation(summary = "Listar usuários")
    PageResponse<UserResponse> list(@ParameterObject @SortDefault("id") Pageable pageable) {
        return service.list(pageable);
    }

    @GetMapping("/me")
    @Operation(summary = "Dados do usuário autenticado")
    UserResponse me() {
        return service.get(currentUser.id());
    }

    @PutMapping("/me/password")
    @Operation(summary = "Trocar a própria senha")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void changeOwnPassword(@Valid @RequestBody ChangePasswordRequest request) {
        service.changeOwnPassword(currentUser.id(), request);
    }

    @GetMapping("/{id}")
    @Operation(summary = "Detalhe de um usuário")
    UserResponse get(@PathVariable long id) {
        return service.get(id);
    }

    @PutMapping("/{id}")
    @Operation(summary = "Editar nome, e-mail e perfil")
    UserResponse update(@PathVariable long id, @Valid @RequestBody UpdateUserRequest request) {
        return service.update(currentUser.id(), id, request);
    }

    @PatchMapping("/{id}/status")
    @Operation(summary = "Ativar ou desativar")
    UserResponse changeStatus(@PathVariable long id, @Valid @RequestBody UserStatusRequest request) {
        return service.changeStatus(currentUser.id(), id, request.active());
    }
}
