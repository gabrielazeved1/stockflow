package com.stockflow.identity.internal;

import com.stockflow.shared.AuditAction;
import com.stockflow.shared.AuditEntityType;
import com.stockflow.shared.AuditEvent;
import com.stockflow.shared.BusinessRuleException;
import com.stockflow.shared.ChangeSet;
import com.stockflow.shared.DomainException;
import com.stockflow.shared.DuplicateResourceException;
import com.stockflow.shared.ProblemType;
import com.stockflow.shared.PageResponse;
import com.stockflow.shared.ResourceNotFoundException;
import java.util.Map;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class UserService {

    private static final String EMAIL_UNIQUE_INDEX = "uq_users_email";

    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final RefreshTokens refreshTokens;
    private final JdbcClient jdbc;
    private final ApplicationEventPublisher events;

    UserService(UserRepository users, PasswordEncoder passwordEncoder, RefreshTokens refreshTokens,
            JdbcClient jdbc, ApplicationEventPublisher events) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.refreshTokens = refreshTokens;
        this.jdbc = jdbc;
        this.events = events;
    }

    @Transactional
    UserResponse create(CreateUserRequest request) {
        if (users.existsByEmailIgnoreCase(request.email())) {
            throw emailInUse(request.email());
        }
        var user = new User(request.name(), request.email(), passwordEncoder.encode(request.password()),
                request.role());
        var saved = saveCheckingEmail(user);
        audit(AuditAction.CREATED, saved, new ChangeSet()
                .change("name", null, saved.getName())
                .change("email", null, saved.getEmail())
                .change("role", null, saved.getRole())
                .change("active", null, saved.isActive()));
        return UserResponse.from(saved);
    }

    // a checagem prévia não impede a corrida, quem decide é o índice único
    private User saveCheckingEmail(User user) {
        try {
            return users.saveAndFlush(user);
        } catch (DataIntegrityViolationException ex) {
            if (ex.getCause() instanceof ConstraintViolationException violation
                    && EMAIL_UNIQUE_INDEX.equals(violation.getConstraintName())) {
                throw emailInUse(user.getEmail());
            }
            throw ex;
        }
    }

    @Transactional
    UserResponse update(long actorId, long id, UpdateUserRequest request) {
        lockAdminInvariant();
        var user = users.findById(id).orElseThrow(() -> notFound(id));
        if (request.version() != user.getVersion()) {
            throw new DomainException(ProblemType.CONCURRENT_MODIFICATION,
                    ProblemType.CONCURRENT_MODIFICATION.defaultDetail());
        }
        if (users.findByEmailIgnoreCase(request.email()).filter(other -> !other.getId().equals(id)).isPresent()) {
            throw emailInUse(request.email());
        }
        var roleChanged = user.getRole() != request.role();
        if (roleChanged) {
            refuseSelfRoleChange(actorId, id);
            if (request.role() != Role.ADMIN) {
                refuseLosingLastActiveAdmin(user);
            }
        }
        var changes = new ChangeSet()
                .change("name", user.getName(), request.name())
                .change("email", user.getEmail(), request.email())
                .change("role", user.getRole(), request.role());
        user.rename(request.name());
        user.changeEmail(request.email());
        user.changeRole(request.role());
        var saved = saveCheckingEmail(user);
        if (!changes.isEmpty()) {
            audit(AuditAction.UPDATED, saved, changes);
        }
        if (roleChanged) {
            // o perfil novo só vale em um acesso novo, a renovação não pode manter a sessão do perfil antigo
            refreshTokens.revokeAllOf(id);
        }
        return UserResponse.from(saved);
    }

    @Transactional
    UserResponse changeStatus(long actorId, long id, boolean active) {
        lockAdminInvariant();
        var user = users.findById(id).orElseThrow(() -> notFound(id));
        var wasActive = user.isActive();
        if (active) {
            user.activate();
        } else {
            refuseSelfDeactivation(actorId, id);
            refuseLosingLastActiveAdmin(user);
            user.deactivate();
            refreshTokens.revokeAllOf(id);
        }
        var saved = users.saveAndFlush(user);
        if (wasActive != active) {
            audit(active ? AuditAction.ACTIVATED : AuditAction.DEACTIVATED, saved,
                    new ChangeSet().change("active", wasActive, active));
        }
        return UserResponse.from(saved);
    }

    @Transactional
    void changeOwnPassword(long actorId, ChangePasswordRequest request) {
        var user = users.findById(actorId).orElseThrow(() -> notFound(actorId));
        if (!passwordEncoder.matches(request.currentPassword(), user.getPasswordHash())) {
            throw new BusinessRuleException("A senha atual não confere.");
        }
        user.changePasswordHash(passwordEncoder.encode(request.newPassword()));
        users.saveAndFlush(user);
        // o registro diz só que a senha mudou, nunca o valor nem o hash
        events.publishEvent(new AuditEvent(AuditEntityType.USER, actorId, AuditAction.UPDATED,
                Map.of("password", "changed")));
        // quem tinha a senha antiga não pode continuar renovando a sessão com ela
        refreshTokens.revokeAllOf(actorId);
    }

    @Transactional(readOnly = true)
    PageResponse<UserResponse> list(Pageable pageable) {
        var page = users.findAll(pageable);
        return PageResponse.of(page.map(UserResponse::from).getContent(), page.getNumber(), page.getSize(),
                page.getTotalElements());
    }

    @Transactional(readOnly = true)
    UserResponse get(long id) {
        return UserResponse.from(users.findById(id).orElseThrow(() -> notFound(id)));
    }

    // serializa toda operação que pode tirar um ADMIN ativo, senão dois ADMINs se desativando ao mesmo tempo
    // passam cada um pela checagem de "existe outro" e o sistema fica sem administrador (RN20, CT-08)
    private void lockAdminInvariant() {
        jdbc.sql("SELECT pg_advisory_xact_lock(hashtextextended('stockflow.admin-invariant', 0))")
                .query(resultSet -> { });
    }

    private static void refuseSelfDeactivation(long actorId, long targetId) {
        if (actorId == targetId) {
            throw new BusinessRuleException("Você não pode desativar a própria conta.");
        }
    }

    private static void refuseSelfRoleChange(long actorId, long targetId) {
        if (actorId == targetId) {
            throw new BusinessRuleException("Você não pode alterar o próprio perfil.");
        }
    }

    private void refuseLosingLastActiveAdmin(User target) {
        var isActiveAdmin = target.getRole() == Role.ADMIN && target.isActive();
        if (isActiveAdmin && !users.existsOtherActiveAdmin(target.getId())) {
            throw new BusinessRuleException("O sistema precisa de pelo menos um administrador ativo.");
        }
    }

    private void audit(AuditAction action, User user, ChangeSet changes) {
        events.publishEvent(new AuditEvent(AuditEntityType.USER, user.getId(), action, changes.asMap()));
    }

    private static ResourceNotFoundException notFound(long id) {
        return new ResourceNotFoundException("Usuário " + id + " não encontrado");
    }

    private static DuplicateResourceException emailInUse(String email) {
        return new DuplicateResourceException("Já existe um usuário com o e-mail " + email);
    }
}
