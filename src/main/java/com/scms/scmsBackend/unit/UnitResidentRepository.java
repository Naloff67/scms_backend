package com.scms.scmsBackend.unit;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface UnitResidentRepository extends JpaRepository<UnitResident, UUID> {

	@Query("""
			select new com.scms.scmsBackend.unit.UnitSummary(u.id, u.unitNumber, u.block, r.residentType, r.primaryResident)
			from UnitResident r join Unit u on u.id = r.unitId
			where r.userId = :userId and r.tenantId = :tenantId and r.status = 'active' and u.deletedAt is null
			order by r.primaryResident desc, u.unitNumber
			""")
	List<UnitSummary> findActiveUnitsOf(@Param("tenantId") UUID tenantId, @Param("userId") UUID userId);
}
