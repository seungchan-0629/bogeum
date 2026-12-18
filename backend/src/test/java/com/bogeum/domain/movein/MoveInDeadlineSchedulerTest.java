package com.bogeum.domain.movein;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.bogeum.domain.contract.ContractRepository;
import com.bogeum.domain.contract.model.Contract;
import com.bogeum.domain.notification.NotificationService;
import com.bogeum.domain.property.model.Property;
import com.bogeum.domain.user.model.User;

class MoveInDeadlineSchedulerTest {

	private final ContractRepository contractRepository = mock(ContractRepository.class);
	private final NotificationService notificationService = mock(NotificationService.class);
	private final MoveInDeadlineScheduler scheduler = new MoveInDeadlineScheduler(contractRepository, notificationService);

	@Test
	@DisplayName("내일이 마감인 계약(계약일 = 오늘 - 6일)을 하루치로 찾고, 한 계약에서 실패해도 다음 계약 안내를 이어 간다")
	void findsContractsOfDeadlineEveAndContinuesOnFailure() {
		Contract failing = contract(1L, 11L);
		Contract next = contract(2L, 12L);
		when(contractRepository.findAllWithoutDefectPhotoContractedBetween(LocalDateTime.of(2026, 12, 12, 0, 0),
			LocalDateTime.of(2026, 12, 13, 0, 0))).thenReturn(List.of(failing, next));
		doThrow(new IllegalStateException("저장 실패")).when(notificationService)
			.createMoveInDeadlineNotification(eq(11L), eq(1L), any(), any());

		scheduler.notifyDeadline(LocalDate.of(2026, 12, 18));

		verify(notificationService).createMoveInDeadlineNotification(12L, 2L, "서울특별시 마포구 월드컵로 61",
			LocalDate.of(2026, 12, 19));
	}

	private Contract contract(Long contractId, Long tenantUserId) {
		return Contract.builder().contractId(contractId).tenant(User.builder().userId(tenantUserId).build())
			.property(Property.builder().roadAddress("서울특별시 마포구 월드컵로 61").build()).build();
	}
}
