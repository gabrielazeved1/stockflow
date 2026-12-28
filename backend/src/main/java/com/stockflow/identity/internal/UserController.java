package com.stockflow.identity.internal;

import com.stockflow.identity.CurrentUser;
import com.stockflow.shared.ApiProblems;
import com.stockflow.shared.PageResponse;
import com.stockflow.shared.ProblemType;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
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
    @Operation(summary = "Cadastrar usuário",
            description = "Cria um usuário ativo com o perfil e a senha inicial informados. O e-mail é único.")
    @ApiProblems(value = {ProblemType.VALIDATION_ERROR, ProblemType.DUPLICATE_RESOURCE}, roles = {"ADMIN"})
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
    @Operation(summary = "Listar usuários",
            description = "Lista paginada (padrão 20 por página, máximo 100), ordenada pelo identificador.")
    @ApiProblems(value = ProblemType.VALIDATION_ERROR, roles = {"ADMIN"})
    PageResponse<UserResponse> list(@ParameterObject @SortDefault("id") Pageable pageable) {
        return service.list(pageable);
    }

    @GetMapping("/me")
    @Operation(summary = "Dados do usuário autenticado",
            description = "Devolve o cadastro de quem está autenticado, qualquer que seja o perfil.")
    UserResponse me() {
        return service.get(currentUser.id());
    }

    @PutMapping("/me/password")
    @Operation(summary = "Trocar a própria senha",
            description = "Exige a senha atual. Se ela não conferir, a troca é recusada.")
    @ApiProblems({ProblemType.VALIDATION_ERROR, ProblemType.BUSINESS_RULE_VIOLATION})
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void changeOwnPassword(@Valid @RequestBody ChangePasswordRequest request) {
        service.changeOwnPassword(currentUser.id(), request);
    }

    @GetMapping("/{id}")
    @Operation(summary = "Detalhe de um usuário", description = "Busca um usuário pelo identificador.")
    @ApiProblems(value = {ProblemType.VALIDATION_ERROR, ProblemType.NOT_FOUND}, roles = {"ADMIN"})
    UserResponse get(@Parameter(description = "Identificador do usuário", example = "7") @PathVariable long id) {
        return service.get(id);
    }

    @PutMapping("/{id}")
    @Operation(summary = "Editar nome, e-mail e perfil",
            description = "Exige a versão lida do usuário. Não permite alterar o próprio perfil nem deixar o sistema sem administrador ativo.")
    @ApiProblems(value = {ProblemType.VALIDATION_ERROR, ProblemType.NOT_FOUND, ProblemType.DUPLICATE_RESOURCE,
            ProblemType.CONCURRENT_MODIFICATION, ProblemType.BUSINESS_RULE_VIOLATION}, roles = {"ADMIN"})
    UserResponse update(@Parameter(description = "Identificador do usuário", example = "7") @PathVariable long id,
            @Valid @RequestBody UpdateUserRequest request) {
        return service.update(currentUser.id(), id, request);
    }

    @PatchMapping("/{id}/status")
    @Operation(summary = "Ativar ou desativar",
            description = "Não permite desativar a própria conta nem o último administrador ativo.")
    @ApiProblems(value = {ProblemType.VALIDATION_ERROR, ProblemType.NOT_FOUND, ProblemType.BUSINESS_RULE_VIOLATION}, roles = {"ADMIN"})
    UserResponse changeStatus(@Parameter(description = "Identificador do usuário", example = "7") @PathVariable long id,
            @Valid @RequestBody UserStatusRequest request) {
        return service.changeStatus(currentUser.id(), id, request.active());
    }
}
