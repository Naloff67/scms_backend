package com.scms.scmsBackend.user;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface UserRepository extends JpaRepository<User, UUID> {

	Optional<User> findByTenantIdAndEmailIgnoreCaseAndDeletedAtIsNull(UUID tenantId, String email);

	Optional<User> findByTenantIdAndPhoneAndDeletedAtIsNull(UUID tenantId, String phone);

	Optional<User> findByKeycloakIdAndTenantIdAndDeletedAtIsNull(UUID keycloakId, UUID tenantId);

	/** Counts a failed attempt and locks the account once {@code maxFailures} is reached. Atomic in the database. */
	@Modifying
	@Transactional
	@Query("""
			update User u
			set u.failedLoginCount = u.failedLoginCount + 1,
			    u.lockedUntil = case when u.failedLoginCount + 1 >= :maxFailures then :lockUntil else u.lockedUntil end
			where u.id = :id
			""")
	void recordFailedLogin(@Param("id") UUID id, @Param("maxFailures") int maxFailures,
			@Param("lockUntil") Instant lockUntil);

	@Modifying
	@Transactional
	@Query("update User u set u.failedLoginCount = 0, u.lockedUntil = null where u.id = :id")
	void clearLock(@Param("id") UUID id);

	/** Records a successful login and links the Keycloak account on first use. */
	@Modifying
	@Transactional
	@Query(value = """
			update users
			set failed_login_count = 0, locked_until = null,
			    last_login_at = :now, last_login_ip = :ip, last_login_device = :device,
			    keycloak_id = coalesce(keycloak_id, :keycloakId), updated_at = :now
			where id = :id
			""", nativeQuery = true)
	void recordSuccessfulLogin(@Param("id") UUID id, @Param("keycloakId") UUID keycloakId, @Param("now") Instant now,
			@Param("ip") String ip, @Param("device") String device);
}
