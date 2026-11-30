package com.bogeum.domain.contract;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import com.bogeum.common.enums.LeaseType;
import com.bogeum.common.enums.PropertyStatus;
import com.bogeum.common.enums.Role;
import com.bogeum.domain.chat.ChatService;
import com.bogeum.domain.contract.model.Contract;
import com.bogeum.domain.property.PropertyRepository;
import com.bogeum.domain.property.model.Property;
import com.bogeum.domain.user.UserRepository;
import com.bogeum.domain.user.model.User;
import com.bogeum.utils.ImageProcessor;

/**
 * 로그인 정보의 계약상 역할이 실제 DB의 계약 당사자 기준으로 나오는지 H2로 확인한다 (PROPERTY_011).
 */
@DataJpaTest(properties = {
	"spring.datasource.url=jdbc:h2:mem:bogeum-contract-role-test;MODE=MySQL;NON_KEYWORDS=USER;DB_CLOSE_DELAY=-1",
	"spring.datasource.driver-class-name=org.h2.Driver",
	"spring.datasource.username=sa", "spring.datasource.password=",
	"spring.jpa.hibernate.ddl-auto=create-drop", "spring.sql.init.mode=never"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(ContractService.class)
class ContractRoleReadTest {

	@Autowired
	private ContractService contractService;
	@Autowired
	private ContractRepository contractRepository;
	@Autowired
	private PropertyRepository propertyRepository;
	@Autowired
	private UserRepository userRepository;
	// 역할 조회에 쓰지 않는 의존성
	@MockitoBean
	private ChatService chatService;
	@MockitoBean
	private ImageProcessor imageProcessor;

	@Test
	@DisplayName("임대인·임차인으로 맺은 계약에 따라 LANDLORD·TENANT를 주고, 끝난 계약도 포함하며, 계약이 없으면 빈 목록을 준다")
	void readsContractRolesFromContracts() {
		User agent = user("김중개", Role.AGENT);
		User both = user("박임대", Role.USER);
		User tenant = user("최세입", Role.USER);
		User landlord = user("오임대", Role.USER);
		User none = user("남세입", Role.USER);
		contract(both, tenant, agent, LocalDateTime.of(2027, 3, 24, 0, 0));
		// 끝난 계약이어도 역할은 남는다
		contract(landlord, both, agent, LocalDateTime.of(2025, 1, 31, 0, 0));

		assertEquals(List.of("LANDLORD", "TENANT"), contractService.readContractRoles(both.getUserId()));
		assertEquals(List.of("TENANT"), contractService.readContractRoles(tenant.getUserId()));
		assertEquals(List.of("LANDLORD"), contractService.readContractRoles(landlord.getUserId()));
		assertEquals(List.of(), contractService.readContractRoles(none.getUserId()));
	}

	private void contract(User landlord, User tenant, User agent, LocalDateTime endAt) {
		Property property = propertyRepository.saveAndFlush(Property.builder().landlord(landlord).agent(agent)
			.leaseType(LeaseType.JEONSE).deposit(BigDecimal.valueOf(300_000_000)).roadAddress("서울특별시 마포구 월드컵로 61")
			.propertyStatus(PropertyStatus.CONTRACTED).build());
		contractRepository.saveAndFlush(Contract.builder().property(property).landlord(landlord).tenant(tenant).agent(agent)
			.leaseType(LeaseType.JEONSE).deposit(BigDecimal.valueOf(300_000_000)).monthlyRent(BigDecimal.ZERO)
			.startAt(endAt.minusYears(2)).endAt(endAt).brokerageFee(BigDecimal.valueOf(1_200_000))
			.contractedAt(endAt.minusYears(2).minusDays(14)).build());
	}

	private User user(String name, Role role) {
		return userRepository.saveAndFlush(User.builder().email(UUID.randomUUID() + "@example.com").passwordHash("hash")
			.name(name).phone("010" + (int) (Math.random() * 100_000_000)).role(role).build());
	}
}
