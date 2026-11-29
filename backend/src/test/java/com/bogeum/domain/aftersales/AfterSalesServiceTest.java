package com.bogeum.domain.aftersales;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.Arguments;
import java.util.Arrays;
import java.util.stream.Stream;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import com.bogeum.common.enums.AsStatus;
import com.bogeum.common.exception.ErrorCode;
import com.bogeum.domain.aftersales.model.AfterSalesDto;
import com.bogeum.domain.aftersales.model.AfterSalesRequest;
import com.bogeum.domain.aftersales.model.AfterSalesRequestImage;
import com.bogeum.domain.aftersales.model.AfterSalesComment;
import com.bogeum.domain.contract.ContractRepository;
import com.bogeum.domain.contract.model.Contract;
import com.bogeum.domain.property.model.Property;
import com.bogeum.domain.user.model.User;
import com.bogeum.utils.ImageProcessor;

/** 접수 규칙과 임대인 조회의 DTO·권한 분기를 DB 없이 확인한다. 실제 DB 조건은 통합 테스트에서 검증한다. */
class AfterSalesServiceTest {
	private final AfterSalesRepository requests = mock(AfterSalesRepository.class);
	private final ContractRepository contracts = mock(ContractRepository.class);
	private final AfterSalesRequestImageRepository images = mock(AfterSalesRequestImageRepository.class);
	private final AfterSalesCommentRepository comments = mock(AfterSalesCommentRepository.class);
	private final ImageProcessor processor = mock(ImageProcessor.class);
	@SuppressWarnings("unchecked")
	private final ObjectProvider<AfterSalesImageStorage> provider = mock(ObjectProvider.class);
	private final AfterSalesImageStorage storage = mock(AfterSalesImageStorage.class);
	private final ApplicationEventPublisher eventPublisher = mock(ApplicationEventPublisher.class);
	private final LocalDate today = LocalDate.now(ZoneId.of("Asia/Seoul"));
	private AfterSalesService service;
	private final AfterSalesDto.CreateRequest request = new AfterSalesDto.CreateRequest(1L, " 누수 수리 ");

	@BeforeEach
	void setUp() {
		service = new AfterSalesService(requests, contracts, images, comments, processor, provider, 10, eventPublisher);
		when(requests.save(any())).thenAnswer(call -> call.getArgument(0));
	}

	@AfterEach
	void clearSynchronization() {
		if (TransactionSynchronizationManager.isSynchronizationActive()) {
			TransactionSynchronizationManager.clearSynchronization();
		}
	}

	private void contract(LocalDate start, LocalDate end) {
		when(contracts.findById(1L)).thenReturn(Optional.of(Contract.builder()
			.tenant(User.builder().userId(7L).name("임차인").build()).property(Property.builder().propertyId(3L)
				.landlord(User.builder().userId(5L).build()).roadAddress("서울특별시 마포구 테스트로 1").build())
			.startAt(start.atTime(23, 59)).endAt(end.atStartOfDay()).build()));
	}

	@Test
	void includesStartAndEndDatesAndAllowsNoPhotos() {
		contract(today, today);
		assertEquals(AsStatus.RECEIVED, service.createAfterSalesRequest(7L, request, null).getAsStatus());
		var captor = org.mockito.ArgumentCaptor.forClass(AfterSalesRequest.class);
		verify(requests).save(captor.capture());
		assertEquals(7L, captor.getValue().getTenant().getUserId());
		assertEquals(3L, captor.getValue().getProperty().getPropertyId());
		assertEquals("누수 수리", captor.getValue().getContent());
		verifyNoInteractions(provider, images);
		// 매물 임대인에게 알린다 (NOTIFY_015). 목 저장소라 접수 번호는 비어 있다
		verify(eventPublisher).publishEvent(new AfterSalesRequestCreatedEvent(null, 5L, "임차인", "서울특별시 마포구 테스트로 1"));
	}

	@Test
	void rejectsOtherTenantBeforeSaving() {
		contract(today, today);
		assertEquals(ErrorCode.ACCESS_DENIED, assertThrows(AfterSalesException.class,
			() -> service.createAfterSalesRequest(8L, request, null)).getErrorCode());
		verify(requests, never()).save(any());
		verifyNoInteractions(eventPublisher);
	}

	@Test
	void rejectsBeforeStartAndAfterEnd() {
		for (int offset : List.of(-1, 1)) {
			contract(today.plusDays(offset), today.plusDays(offset));
			assertEquals(ErrorCode.AS_OUTSIDE_CONTRACT, assertThrows(AfterSalesException.class,
				() -> service.createAfterSalesRequest(7L, request, null)).getErrorCode());
		}
		verify(requests, never()).save(any());
	}

	@Test
	void rejectsMissingContract() {
		when(contracts.findById(1L)).thenReturn(Optional.empty());
		assertEquals(ErrorCode.AS_CONTRACT_NOT_FOUND, assertThrows(AfterSalesException.class,
			() -> service.createAfterSalesRequest(7L, request, null)).getErrorCode());
	}

	@Test
	void failsClosedWithoutStorage() {
		contract(today, today);
		assertEquals(ErrorCode.AS_STORAGE_UNAVAILABLE, assertThrows(AfterSalesException.class,
			() -> service.createAfterSalesRequest(7L, request, List.of(photo()))).getErrorCode());
		verify(requests, never()).save(any());
		verifyNoInteractions(eventPublisher);
	}

	@Test
	void acceptsOnePhotoAndCleansUpOnCommitFailure() {
		contract(today, today);
		when(provider.getIfAvailable()).thenReturn(storage);
		when(processor.process(any())).thenReturn(new byte[]{1, 2});
		// 프록시 없는 단위 테스트이므로 동기화를 직접 열고 아래에서 롤백 완료 콜백을 실행한다.
		TransactionSynchronizationManager.initSynchronization();
		service.createAfterSalesRequest(7L, request, List.of(photo()));
		var key = org.mockito.ArgumentCaptor.forClass(String.class);
		verify(storage).write(key.capture(), any());
		assertTrue(key.getValue().startsWith("as/7/"));
		verify(images).save(any());
		TransactionSynchronizationManager.getSynchronizations().forEach(sync -> sync.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK));
		verify(storage).delete(key.getValue());
	}

	@Test
	void storageFailureDoesNotReturnSuccessAndCleansAttemptedKeys() {
		contract(today, today);
		when(provider.getIfAvailable()).thenReturn(storage);
		when(processor.process(any())).thenReturn(new byte[]{1});
		doThrow(new IllegalStateException("storage failed")).when(storage).write(any(), any());
		TransactionSynchronizationManager.initSynchronization();
		assertEquals(ErrorCode.AS_STORAGE_UNAVAILABLE, assertThrows(AfterSalesException.class,
			() -> service.createAfterSalesRequest(7L, request, List.of(photo()))).getErrorCode());
		TransactionSynchronizationManager.getSynchronizations().forEach(sync -> sync.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK));
		verify(storage).delete(any());
		verifyNoInteractions(images, eventPublisher);
	}

	@Test
	void readsOwnedRequestsWithPageAndSort() {
		var request = receivedRequest();
		var pageable = org.mockito.ArgumentCaptor.forClass(Pageable.class);
		when(requests.findAllByProperty_Landlord_UserId(eq(7L), pageable.capture()))
			.thenAnswer(call -> new PageImpl<>(List.of(request), call.getArgument(1), 6));

		var response = service.readReceivedAfterSalesRequests(7L, 2);

		assertEquals(1, pageable.getValue().getPageNumber());
		assertEquals(5, pageable.getValue().getPageSize());
		assertEquals(Sort.by(Sort.Direction.DESC, "createdAt", "asRequestId"), pageable.getValue().getSort());
		assertEquals(2, response.getPage());
		assertEquals(2, response.getTotalPages());
		assertEquals(6, response.getTotalElements());
		var item = response.getRequests().get(0);
		assertEquals(10L, item.getAsRequestId());
		assertEquals(3L, item.getPropertyId());
		assertEquals("서울특별시 마포구 테스트로 1", item.getRoadAddress());
		assertEquals("101호", item.getDetailAddress());
		assertEquals("임차인", item.getTenantName());
		assertEquals("누수 수리", item.getContent());
		assertEquals(AsStatus.CHECKING, item.getAsStatus());
		assertEquals(request.getCreatedAt(), item.getCreatedAt());
		verifyNoInteractions(contracts, images, provider, processor, storage);
	}

	@ParameterizedTest
	@ValueSource(ints = {0, -1})
	void readsFirstPageWhenPageIsTooSmall(int page) {
		when(requests.findAllByProperty_Landlord_UserId(eq(7L), any()))
			.thenAnswer(call -> new PageImpl<>(List.of(), call.getArgument(1), 0));

		var response = service.readReceivedAfterSalesRequests(7L, page);

		assertEquals(1, response.getPage());
		assertTrue(response.getRequests().isEmpty());
		assertEquals(0, response.getTotalPages());
		assertEquals(0, response.getTotalElements());
	}

	@Test
	void readsDetailWithReadUrlFromStorage() {
		var request = receivedRequest();
		when(requests.findByAsRequestIdAndProperty_Landlord_UserId(10L, 7L)).thenReturn(Optional.of(request));
		when(images.findAllByAsRequest_AsRequestIdOrderByCreatedAtAscAsRequestImageIdAsc(10L)).thenReturn(List.of(
			AfterSalesRequestImage.builder().asRequestImageId(20L).asRequest(request).fileKey("private/as/photo.jpg")
				.createdAt(request.getCreatedAt()).build()));
		when(provider.getIfAvailable()).thenReturn(storage);
		when(storage.createReadUrl("private/as/photo.jpg")).thenReturn("https://example.com/photo.jpg?signature");

		var response = service.readAfterSalesRequest(7L, 10L);

		assertEquals(10L, response.getAsRequestId());
		assertEquals(3L, response.getPropertyId());
		assertEquals("임차인", response.getTenantName());
		assertEquals("누수 수리", response.getContent());
		assertEquals(AsStatus.CHECKING, response.getAsStatus());
		assertEquals(request.getUpdatedAt(), response.getUpdatedAt());
		assertEquals(20L, response.getImages().get(0).getAsRequestImageId());
		assertEquals("https://example.com/photo.jpg?signature", response.getImages().get(0).getUrl());
		assertEquals(request.getCreatedAt(), response.getImages().get(0).getCreatedAt());
		verify(storage, never()).write(any(), any());
		verify(storage, never()).delete(any());
		verifyNoInteractions(contracts, processor);
	}

	@Test
	void readsDetailWithoutUrlWhenStorageIsUnavailable() {
		var request = receivedRequest();
		when(requests.findByAsRequestIdAndProperty_Landlord_UserId(10L, 7L)).thenReturn(Optional.of(request));
		when(images.findAllByAsRequest_AsRequestIdOrderByCreatedAtAscAsRequestImageIdAsc(10L)).thenReturn(List.of(
			AfterSalesRequestImage.builder().asRequestImageId(20L).asRequest(request).fileKey("private/as/photo.jpg")
				.createdAt(request.getCreatedAt()).build()));

		var response = service.readAfterSalesRequest(7L, 10L);

		assertEquals(20L, response.getImages().get(0).getAsRequestImageId());
		assertNull(response.getImages().get(0).getUrl());
		verifyNoInteractions(storage);
	}

	@Test
	void readsDetailWithoutPhotos() {
		when(requests.findByAsRequestIdAndProperty_Landlord_UserId(10L, 7L))
			.thenReturn(Optional.of(receivedRequest()));
		when(images.findAllByAsRequest_AsRequestIdOrderByCreatedAtAscAsRequestImageIdAsc(10L)).thenReturn(List.of());

		assertTrue(service.readAfterSalesRequest(7L, 10L).getImages().isEmpty());
		verifyNoInteractions(provider, processor, storage);
	}

	@Test
	void rejectsUnavailableDetailBeforeReadingImages() {
		when(requests.findByAsRequestIdAndProperty_Landlord_UserId(10L, 7L)).thenReturn(Optional.empty());

		assertEquals(ErrorCode.AS_REQUEST_NOT_FOUND, assertThrows(AfterSalesException.class,
			() -> service.readAfterSalesRequest(7L, 10L)).getErrorCode());
		verify(requests, never()).findById(any());
		verifyNoInteractions(images, contracts, provider, processor, storage);
	}

	@Test
	void createsCommentForOwnerWithoutChangingStatus() {
		var asRequest = receivedRequest();
		when(requests.findForUpdateByAsRequestIdAndProperty_Landlord_UserId(10L, 7L)).thenReturn(Optional.of(asRequest));
		when(comments.save(any())).thenAnswer(call -> {
			AfterSalesComment comment = call.getArgument(0);
			return AfterSalesComment.builder().asCommentId(30L).asRequest(comment.getAsRequest()).author(comment.getAuthor())
				.content(comment.getContent()).createdAt(asRequest.getCreatedAt()).build();
		});

		var response = service.createAfterSalesComment(7L, 10L, new AfterSalesDto.CommentCreateRequest("  기사 방문 예정  "));

		var captor = org.mockito.ArgumentCaptor.forClass(AfterSalesComment.class);
		verify(comments).save(captor.capture());
		assertSame(asRequest, captor.getValue().getAsRequest());
		assertEquals(7L, captor.getValue().getAuthor().getUserId());
		assertEquals("기사 방문 예정", captor.getValue().getContent());
		assertEquals(30L, response.getAsCommentId());
		assertEquals(10L, response.getAsRequestId());
		assertEquals("임대인", response.getAuthorName());
		assertEquals(asRequest.getCreatedAt(), response.getCreatedAt());
		assertEquals(AsStatus.CHECKING, asRequest.getAsStatus());
		verify(requests, never()).save(any());
		verifyNoInteractions(images, contracts, provider, processor, storage);
		// 접수한 임차인에게 답변을 알린다 (NOTIFY_016)
		verify(eventPublisher).publishEvent(new AfterSalesCommentCreatedEvent(10L, 8L, "서울특별시 마포구 테스트로 1"));
	}

	@Test
	void rejectsCommentOnCompletedRequest() {
		var asRequest = receivedRequest();
		asRequest.changeStatus(AsStatus.COMPLETED);
		when(requests.findForUpdateByAsRequestIdAndProperty_Landlord_UserId(10L, 7L)).thenReturn(Optional.of(asRequest));

		assertEquals(ErrorCode.AS_ALREADY_COMPLETED, assertThrows(AfterSalesException.class,
			() -> service.createAfterSalesComment(7L, 10L, new AfterSalesDto.CommentCreateRequest("추가 조치"))).getErrorCode());
		verifyNoInteractions(comments, eventPublisher);
	}

	@ParameterizedTest
	@ValueSource(strings = {"comment", "status"})
	void rejectsWritesWithoutOwnedRequest(String operation) {
		when(requests.findForUpdateByAsRequestIdAndProperty_Landlord_UserId(10L, 7L)).thenReturn(Optional.empty());

		var exception = assertThrows(AfterSalesException.class, () -> {
			if (operation.equals("comment")) {
				service.createAfterSalesComment(7L, 10L, new AfterSalesDto.CommentCreateRequest("조치"));
			} else {
				service.updateAfterSalesStatus(7L, 10L, new AfterSalesDto.StatusUpdateRequest("CHECKING"));
			}
		});
		assertEquals(ErrorCode.AS_REQUEST_NOT_FOUND, exception.getErrorCode());
		verifyNoInteractions(comments, images, contracts, provider, processor, storage, eventPublisher);
	}

	@Test
	void includesCommentsInDetailWithoutExposingUserEntities() {
		var request = receivedRequest();
		when(requests.findByAsRequestIdAndProperty_Landlord_UserId(10L, 7L)).thenReturn(Optional.of(request));
		when(comments.findAllByAsRequest_AsRequestIdOrderByCreatedAtAscAsCommentIdAsc(10L)).thenReturn(List.of(
			AfterSalesComment.builder().asCommentId(30L).asRequest(request).author(request.getProperty().getLandlord())
				.content("기사 방문 예정").createdAt(request.getCreatedAt()).build()));

		var response = service.readAfterSalesRequest(7L, 10L);

		assertEquals(1, response.getComments().size());
		assertEquals(30L, response.getComments().get(0).getAsCommentId());
		assertEquals("임대인", response.getComments().get(0).getAuthorName());
		assertEquals("기사 방문 예정", response.getComments().get(0).getContent());
		assertTrue(response.getImages().isEmpty());
	}

	@ParameterizedTest
	@MethodSource("openStatusTransitions")
	void changesOpenStatusFreelyWithoutTouchingComments(AsStatus current, AsStatus target) {
		var request = receivedRequest();
		request.changeStatus(current);
		when(requests.findForUpdateByAsRequestIdAndProperty_Landlord_UserId(10L, 7L)).thenReturn(Optional.of(request));

		var response = service.updateAfterSalesStatus(7L, 10L, new AfterSalesDto.StatusUpdateRequest(target.name()));

		assertEquals(10L, response.getAsRequestId());
		assertEquals(target, response.getAsStatus());
		assertEquals(target, request.getAsStatus());
		verify(requests, never()).save(any());
		verifyNoInteractions(comments, images, contracts, provider, processor, storage);
		// 실제로 바뀐 경우만 임차인에게 알리고, 같은 상태 재요청은 알리지 않는다 (NOTIFY_016)
		if (current == target) {
			verifyNoInteractions(eventPublisher);
		} else {
			verify(eventPublisher).publishEvent(new AfterSalesStatusChangedEvent(10L, 8L, "서울특별시 마포구 테스트로 1", target));
		}
	}

	private static Stream<Arguments> openStatusTransitions() {
		return Arrays.stream(AsStatus.values()).filter(status -> status != AsStatus.COMPLETED)
			.flatMap(current -> Arrays.stream(AsStatus.values()).map(target -> Arguments.of(current, target)));
	}

	@ParameterizedTest
	@EnumSource(value = AsStatus.class, names = {"RECEIVED", "CHECKING", "IN_PROGRESS"})
	void rejectsReopeningCompletedRequest(AsStatus target) {
		var request = receivedRequest();
		request.changeStatus(AsStatus.COMPLETED);
		when(requests.findForUpdateByAsRequestIdAndProperty_Landlord_UserId(10L, 7L)).thenReturn(Optional.of(request));

		assertEquals(ErrorCode.AS_ALREADY_COMPLETED, assertThrows(AfterSalesException.class,
			() -> service.updateAfterSalesStatus(7L, 10L, new AfterSalesDto.StatusUpdateRequest(target.name()))).getErrorCode());
		assertEquals(AsStatus.COMPLETED, request.getAsStatus());
		verifyNoInteractions(comments, eventPublisher);
	}

	@Test
	void repeatsCompletedStatusWithoutChange() {
		var request = receivedRequest();
		request.changeStatus(AsStatus.COMPLETED);
		when(requests.findForUpdateByAsRequestIdAndProperty_Landlord_UserId(10L, 7L)).thenReturn(Optional.of(request));

		assertEquals(AsStatus.COMPLETED,
			service.updateAfterSalesStatus(7L, 10L, new AfterSalesDto.StatusUpdateRequest("COMPLETED")).getAsStatus());
		verify(requests, never()).save(any());
		verifyNoInteractions(comments, eventPublisher);
	}

	private AfterSalesRequest receivedRequest() {
		return AfterSalesRequest.builder().asRequestId(10L)
			.property(Property.builder().propertyId(3L).landlord(User.builder().userId(7L).name("임대인").build())
				.roadAddress("서울특별시 마포구 테스트로 1").detailAddress("101호").build())
			.tenant(User.builder().userId(8L).name("임차인").build()).content("누수 수리").asStatus(AsStatus.CHECKING)
			.createdAt(LocalDateTime.of(2026, 11, 6, 10, 0)).updatedAt(LocalDateTime.of(2026, 11, 6, 11, 0)).build();
	}

	private MockMultipartFile photo() {
		return new MockMultipartFile("images", "photo.png", "image/png", new byte[]{1});
	}
}
