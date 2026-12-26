package com.stockflow.identity.internal;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface UserRepository extends JpaRepository<User, Long> {

    // lower() explícito para usar o índice uq_users_email, o derivado usaria upper()
    @Query("select u from User u where lower(u.email) = lower(:email)")
    Optional<User> findByEmailIgnoreCase(String email);

    @Query("select count(u) > 0 from User u where lower(u.email) = lower(:email)")
    boolean existsByEmailIgnoreCase(String email);

    boolean existsByRole(Role role);

    boolean existsByRoleAndActiveTrueAndIdNot(Role role, Long excludedId);

    default boolean existsOtherActiveAdmin(Long excludedId) {
        return existsByRoleAndActiveTrueAndIdNot(Role.ADMIN, excludedId);
    }
}
