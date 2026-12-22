package com.lendbridge.user;

import com.lendbridge.role.RoleName;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface UserRepository extends JpaRepository<User, Long>, JpaSpecificationExecutor<User> {

    @Query("select u from User u join fetch u.role where lower(u.email) = lower(:email)")
    Optional<User> findByEmailIgnoreCase(@Param("email") String email);

    @Query("select count(u) > 0 from User u where lower(u.email) = lower(:email)")
    boolean existsByEmailIgnoreCase(@Param("email") String email);

    @Query("select u from User u join fetch u.role r where r.name = :role")
    List<User> findByRoleName(@Param("role") RoleName role);

    @Query("select u from User u join fetch u.role r where r.name = :role and u.status = :status")
    List<User> findByRoleNameAndStatus(@Param("role") RoleName role, @Param("status") UserStatus status);

    @Query("select count(u) from User u join u.role r where r.name = :role and u.status = :status")
    long countByRoleNameAndStatus(@Param("role") RoleName role, @Param("status") UserStatus status);

    long countByStatus(UserStatus status);

    @Query("select count(u) from User u join u.role r where r.name = :role")
    long countByRoleName(@Param("role") RoleName role);
}
