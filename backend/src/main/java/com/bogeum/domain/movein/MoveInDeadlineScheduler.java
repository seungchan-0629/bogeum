package com.bogeum.domain.movein;

import java.time.LocalDate;
import java.time.ZoneId;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.bogeum.domain.contract.ContractRepository;
import com.bogeum.domain.contract.model.Contract;
import com.bogeum.domain.notification.NotificationService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 매일 아침 입주 하자 사진 업로드 마감 하루 전인 계약을 찾아, 아직 사진을 올리지 않은 임차인에게 안내한다 (NOTIFY_018).
 * 서버 시간대와 관계없이 한국 날짜·시각으로 돈다. 업로드 기한 검사(MoveInService)도 한국 날짜 기준이다
 */
@Component
@Slf4j
@RequiredArgsConstructor
public class MoveInDeadlineScheduler {

	private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

	private final ContractRepository contractRepository;
	private final NotificationService notificationService;

	@Scheduled(cron = "0 0 9 * * *", zone = "Asia/Seoul")
	public void notifyDeadline() {
		notifyDeadline(LocalDate.now(SEOUL));
	}

	// 마감일은 계약일 + 7일이라, 내일이 마감인 계약은 계약일이 오늘 - 6일이다
	void notifyDeadline(LocalDate today) {
		LocalDate deadline = today.plusDays(1);
		LocalDate contractedDate = deadline.minusDays(MoveInService.UPLOAD_PERIOD_DAYS);
		for (Contract contract : contractRepository.findAllWithoutDefectPhotoContractedBetween(
				contractedDate.atStartOfDay(), contractedDate.plusDays(1).atStartOfDay())) {
			try {
				notificationService.createMoveInDeadlineNotification(contract.getTenant().getUserId(),
					contract.getContractId(), contract.getProperty().getRoadAddress(), deadline);
			} catch (RuntimeException exception) {
				log.error("입주 하자 사진 기한 알림 생성 실패: contractId={}", contract.getContractId(), exception);
			}
		}
	}
}
