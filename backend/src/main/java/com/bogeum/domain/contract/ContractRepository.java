package com.bogeum.domain.contract;

import java.util.List;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import com.bogeum.domain.contract.model.Contract;

/** AS 접수 시 임차인·매물·계약 기간을 확인할 계약을 조회한다. */
public interface ContractRepository extends JpaRepository<Contract, Long> {

	// 중개 이력에 매물 주소와 임대인·임차인 이름을 보여 줘서 함께 가져온다 (AGENT_003)
	@EntityGraph(attributePaths = {"property", "landlord", "tenant"})
	Page<Contract> findAllByAgent_UserId(Long agentUserId, Pageable pageable);

	@EntityGraph(attributePaths = {"property"})
	List<Contract> findAllByTenant_UserIdOrderByContractedAtDescContractIdDesc(Long tenantUserId);

	@EntityGraph(attributePaths = {"property"})
	List<Contract> findAllByLandlord_UserIdOrderByContractedAtDescContractIdDesc(Long landlordUserId);

	// 로그인 정보의 계약상 역할을 정할 때 계약이 있는지만 본다 (PROPERTY_011)
	boolean existsByLandlord_UserId(Long landlordUserId);

	boolean existsByTenant_UserId(Long tenantUserId);
}
