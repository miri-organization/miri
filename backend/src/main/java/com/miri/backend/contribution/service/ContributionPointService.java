package com.miri.backend.contribution.service;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.Assert;

import com.miri.backend.contribution.domain.PointAccount;
import com.miri.backend.contribution.domain.PointLedger;
import com.miri.backend.contribution.domain.PointLedgerKind;
import com.miri.backend.contribution.domain.PointReturnReason;
import com.miri.backend.contribution.domain.Reservations;
import com.miri.backend.contribution.dto.ContributionPointResponse;
import com.miri.backend.contribution.repository.PointAccountRepository;
import com.miri.backend.contribution.repository.PointLedgerRepository;
import com.miri.backend.participation.domain.Participation;
import com.miri.backend.recruitment.domain.Recruitment;

import lombok.RequiredArgsConstructor;

/**
 * 기여 포인트(Task 10-1, 설계 §3.1·§7·§8). 결제 필수 모집의 비담당 신규 참여에 1P를 예약하고, A7 최초 수령에서 확정과 담당자 1P
 * 적립을, 철회·모집 취소·미결제 제외·정산 몫 없음·7일 만료에서 반환을 기록한다. 결제 필수가 아닌 모집에는 아무것도 하지 않는다.
 *
 * <p><b>트랜잭션 경계.</b> 예약·확정·반환은 호출한 주문·모집·구매·결제 서비스가 모집글 행을 잠근 같은 트랜잭션에서 호출해 업무 상태와
 * 함께 커밋·롤백된다. 잠금 순서는 모집글 행 → 영향받는 포인트 계정 행(회원 PK 오름차순)이다. 만료 반환에는 다른 모집글 행이 필요 없다.
 *
 * <p><b>계정 준비.</b> 계정 생성과 초기 지급(WELCOME)은 업무 트랜잭션 안에서 하지 않는다. 필요한 계정이 없으면
 * {@link #executeWithAccounts}가 업무 트랜잭션을 롤백하고 별도의 짧은 트랜잭션에서 계정을 만든 뒤 다시 실행한다. 그 짧은
 * 트랜잭션은 upsert → 계정 행 잠금 → 초기 지급 키 확인 순서라 확인 조회의 읽기 스냅샷이 계정 잠금 뒤에 만들어지고, 먼저 잠금을
 * 가졌던 요청의 초기 지급을 놓치지 않는다. 그래서 초기 지급 확인에 다른 회원 원장의 간격 잠금이 필요 없다. 계정이 없을 때 지갑이
 * 표시하는 값(5P/0P)과 초기 지급만 한 계정의 값이 같으므로, 다시 실행한 업무 트랜잭션이 실패해 초기 지급만 남아도 회원이 보는
 * 잔액은 바뀌지 않는다.
 *
 * <p><b>현재 읽기.</b> 업무 트랜잭션은 앞선 검증 조회로 REPEATABLE READ 스냅샷을 이미 만들었을 수 있다. 그래서 잔액은 계정 행
 * {@code FOR UPDATE}로, 예약의 종료 여부는 계정 범위 {@code FOR UPDATE} 조회로 읽는다. 계정 잠금을 모두 얻은 시각으로 만료를 판정하고
 * 만료된 미종결 예약의 반환을 먼저 기록한 뒤 요청한 작업을 한다. 이미 종료된 예약에는 원장을 추가하지 않는다.
 */
@Service
@RequiredArgsConstructor
public class ContributionPointService {

	/** 계정이 없을 때 한 번 준비하고 다시 실행한다. A7은 참여자 계정이 이미 있으므로 담당자 계정 하나만 준비할 수 있다. */
	private static final int MAX_ATTEMPTS = 3;

	private static final EnumSet<PointLedgerKind> RESERVATION_KINDS = EnumSet.of(PointLedgerKind.RESERVE,
			PointLedgerKind.CAPTURE, PointLedgerKind.RETURN);

	private final PointAccountRepository pointAccountRepository;

	private final PointLedgerRepository pointLedgerRepository;

	private final TransactionTemplate transactionTemplate;

	private final Clock clock;

	// ── 지갑 조회 ──

	/**
	 * 내 포인트(설계 §6). 저장 잔액에 기한이 지난 미종결 예약을 더한 값이 가용 잔액이고, 기한 안의 미종결 예약이 예약 중 포인트다.
	 * 한 읽기 전용 트랜잭션의 스냅샷에서 읽으며 잠그거나 쓰지 않는다. 계정이 없으면 초기 지급 전이므로 5P/0P다.
	 */
	@Transactional(readOnly = true)
	public ContributionPointResponse getMine(Long memberId) {
		PointAccount account = pointAccountRepository.findById(memberId).orElse(null);
		if (account == null) {
			return new ContributionPointResponse(PointLedger.WELCOME_POINTS, 0);
		}
		Reservations reservations = Reservations
				.of(pointLedgerRepository.findByAccountMemberIdAndKindIn(memberId, RESERVATION_KINDS));
		Instant now = now();
		return new ContributionPointResponse(account.getAvailablePoints() + reservations.expiredCount(now),
				reservations.activeCount(now));
	}

	// ── 업무 트랜잭션과 계정 준비 ──

	/**
	 * 포인트를 쓸 수 있는 업무 트랜잭션을 실행한다. 트랜잭션 안에서 필요한 계정이 아직 없으면 그 시도를 롤백하고, 별도 짧은
	 * 트랜잭션에서 계정과 초기 지급을 만든 뒤 처음부터 다시 실행한다. 계정이 이미 있는 대부분의 요청과 포인트를 쓰지 않는 요청은
	 * 한 번에 끝나고, 모집글 행 잠금이 트랜잭션의 첫 DB 동작이라는 기존 순서도 그대로다. 계정은 지워지지 않으므로 회원당 한 번만
	 * 다시 실행된다.
	 *
	 * <p>바깥 트랜잭션이 이미 있으면 기존 {@code @Transactional}처럼 합류해 한 번만 실행한다. 그 트랜잭션은 다시 실행할 수 없으므로
	 * 계정이 없으면 예외로 끝난다(현재 호출자는 바깥 트랜잭션 없이 부른다).
	 */
	public <T> T executeWithAccounts(TransactionCallback<T> action) {
		if (TransactionSynchronizationManager.isActualTransactionActive()) {
			try {
				return transactionTemplate.execute(action);
			}
			catch (AccountNotPrepared missing) {
				throw new IllegalStateException("point account is missing in an outer transaction: " + missing.memberId,
						missing);
			}
		}
		for (int attempt = 1;; attempt++) {
			try {
				return transactionTemplate.execute(action);
			}
			catch (AccountNotPrepared missing) {
				if (attempt >= MAX_ATTEMPTS) {
					throw new IllegalStateException("point account is still missing: " + missing.memberId, missing);
				}
				prepareAccount(missing.memberId);
			}
		}
	}

	/** 계정과 초기 지급을 짧은 트랜잭션에서 만든다. 동시에 준비하는 요청이 있어도 초기 지급은 한 번이다. */
	private void prepareAccount(Long memberId) {
		transactionTemplate.executeWithoutResult(status -> {
			Instant now = now();
			pointAccountRepository.insertIfAbsent(memberId, now);
			PointAccount account = pointAccountRepository.findByIdForUpdate(memberId).orElseThrow();
			// 이 트랜잭션의 첫 일반 조회라 스냅샷이 계정 잠금 뒤에 만들어진다. 먼저 잠금을 가졌던 요청의 초기 지급이 보인다.
			if (pointLedgerRepository.existsByOperationKey(PointLedger.welcomeKey(memberId))) {
				return;
			}
			record(account, PointLedger.welcome(memberId, now));
		});
	}

	// ── 예약(주문 트랜잭션) ──

	/**
	 * 새 참여의 1P 예약. 모집·주문·결제 검증과 참여 저장(PK 확정) 뒤, 같은 트랜잭션에서 호출한다. 기존 주문의 수정·재결제, 담당자 본인
	 * 주문, 결제 필수가 아닌 모집은 호출하지 않거나 아무것도 하지 않는다. 만료분을 먼저 반환한 뒤에도 잔액이 없으면 409
	 * {@code INSUFFICIENT_CONTRIBUTION_POINTS}이며 주문 저장도 롤백된다.
	 */
	public void reserveForNewParticipation(Recruitment recruitment, Participation participation) {
		Long memberId = participation.getMember().getId();
		if (!recruitment.isPaymentRequired() || recruitment.isHostedBy(memberId)) {
			return;
		}
		Locked locked = lock(List.of(memberId));
		record(locked.account(memberId),
				PointLedger.reserve(memberId, recruitment.getId(), participation.getId(), locked.now()));
	}

	// ── 반환(철회·모집 취소·구매 단계) ──

	/** 주문 철회. 참여 행을 지우기 전에 호출한다(원장은 참여 PK로 예약을 찾는다). */
	public void returnOnWithdraw(Recruitment recruitment, Participation participation) {
		Long participationId = participation.getId();
		returnReserves(recruitment,
				reserve -> participationId.equals(reserve.getParticipationId()) ? PointReturnReason.WITHDRAWN : null);
	}

	/** 모집 취소. 실제 PG 환불 성공 여부와 무관하게 그 모집의 미종결 예약을 모두 반환한다. */
	public void returnOnCancel(Recruitment recruitment) {
		returnReserves(recruitment, reserve -> PointReturnReason.RECRUITMENT_CANCELLED);
	}

	/** 구매 시작. 결제 미완료로 구매 대상에서 제외된 참여의 예약을 반환한다. */
	public void returnUnpaid(Recruitment recruitment, Collection<Participation> excluded) {
		List<Long> ids = excluded.stream().map(Participation::getId).toList();
		returnReserves(recruitment,
				reserve -> ids.contains(reserve.getParticipationId()) ? PointReturnReason.UNPAID_EXCLUDED : null);
	}

	/**
	 * 구매 확정. 자동 0원을 저장한 뒤 호출한다. 비담당 참여의 요청 금액이 0원이면 정산 몫이 생기지 않으므로 예약을 반환한다. 전량
	 * 미구매면 {@code NOT_PURCHASED}, 실제 구매가 있는데 0원이면 {@code ZERO_AMOUNT}다. 양수 요청 금액(일부 구매 포함)은 정산 몫이
	 * 생기므로 예약을 유지한다. 구매 시작 때 이미 반환한 제외 참여는 건너뛴다.
	 */
	public void returnWithoutSettlement(Recruitment recruitment, Collection<Participation> participations) {
		Map<Long, PointReturnReason> reasons = new LinkedHashMap<>();
		for (Participation participation : participations) {
			Integer requested = participation.getRequestedAmount();
			if (!recruitment.isHostedBy(participation.getMember().getId()) && requested != null && requested == 0) {
				reasons.put(participation.getId(), participation.isFullyUnpurchased() ? PointReturnReason.NOT_PURCHASED
						: PointReturnReason.ZERO_AMOUNT);
			}
		}
		returnReserves(recruitment, reserve -> reasons.get(reserve.getParticipationId()));
	}

	// ── 확정과 적립(A7 트랜잭션) ──

	/**
	 * A7 최초 수령 저장 직후 같은 트랜잭션에서 호출한다. 참여자의 이 모집 예약이 기한 안이면 확정(CAPTURE)하고 담당자에게 1P를
	 * 적립(EARN)한다. 계정 잠금 시각에 이미 7일이 지났으면 만료 반환만 기록하고 적립하지 않는다. 이미 반환된 예약이나 원본 예약이 없는
	 * 참여는 포인트를 바꾸지 않는다(수령·정산은 그대로 반영된다).
	 */
	public void captureOnReceipt(Recruitment recruitment, Long participantId) {
		if (!recruitment.isPaymentRequired()) {
			return;
		}
		List<PointLedger> reserves = pointLedgerRepository
				.findByRecruitmentIdAndKind(recruitment.getId(), PointLedgerKind.RESERVE).stream()
				.filter(reserve -> reserve.getAccountMemberId().equals(participantId)).toList();
		if (reserves.isEmpty()) {
			return;
		}
		Long hostId = hostId(recruitment);
		Locked locked = lock(List.of(participantId, hostId));
		for (PointLedger reserve : reserves) {
			if (locked.isOpen(reserve)) {
				resolve(locked, reserve, PointLedger.capture(reserve, locked.now()));
				record(locked.account(hostId), PointLedger.earn(reserve, hostId, locked.now()));
			}
		}
	}

	// ── 공통 ──

	/**
	 * 모집의 예약 중 {@code reasons}가 사유를 돌려주는 것을 반환한다. 예약의 존재와 소유자는 모집글 잠금 뒤의 일반 조회로 찾고,
	 * 소유자 계정을 잠근 뒤 아직 열려 있는 것만 반환한다(만료된 것은 잠금 단계에서 만료 사유로 반환된다).
	 */
	private void returnReserves(Recruitment recruitment, Function<PointLedger, @Nullable PointReturnReason> reasons) {
		if (!recruitment.isPaymentRequired()) {
			return;
		}
		Map<PointLedger, PointReturnReason> targets = new LinkedHashMap<>();
		for (PointLedger reserve : pointLedgerRepository.findByRecruitmentIdAndKind(recruitment.getId(),
				PointLedgerKind.RESERVE)) {
			PointReturnReason reason = reasons.apply(reserve);
			if (reason != null) {
				targets.put(reserve, reason);
			}
		}
		if (targets.isEmpty()) {
			return;
		}
		Locked locked = lock(targets.keySet().stream().map(PointLedger::getAccountMemberId).toList());
		targets.forEach((reserve, reason) -> {
			if (locked.isOpen(reserve)) {
				resolve(locked, reserve, PointLedger.returned(reserve, reason, locked.now()));
			}
		});
	}

	/**
	 * 계정 행을 회원 PK 오름차순으로 잠그고, 모두 얻은 시각으로 각 계정의 만료된 미종결 예약을 먼저 반환한다. 다른 모집의 예약이어도
	 * 반환 행에는 원본 예약 FK만 있으므로 그 모집글 행을 읽거나 잠그지 않는다.
	 */
	private Locked lock(Collection<Long> memberIds) {
		List<Long> ordered = memberIds.stream().distinct().sorted().toList();
		// 없는 계정 행을 잠금 조회하면 PK 간격 잠금이 생긴다. 일반 조회로 먼저 확인하고 없으면 이 시도를 롤백한다.
		// 계정은 지워지지 않으므로 보이면 실제로 있다. 늦은 스냅샷 때문에 안 보였으면 다시 실행할 때 보인다.
		for (Long memberId : ordered) {
			if (!pointAccountRepository.existsById(memberId)) {
				throw new AccountNotPrepared(memberId);
			}
		}
		Map<Long, PointAccount> accounts = new LinkedHashMap<>();
		for (Long memberId : ordered) {
			accounts.put(memberId, pointAccountRepository.findByIdForUpdate(memberId).orElseThrow());
		}
		Instant now = now();
		Locked locked = new Locked(now, accounts, new LinkedHashMap<>());
		for (Long memberId : accounts.keySet()) {
			Reservations reservations = Reservations.of(pointLedgerRepository.lockReservationsAndResolutions(memberId));
			locked.reservations().put(memberId, reservations);
			for (PointLedger reserve : reservations.open()) {
				if (reserve.isExpiredAt(now)) {
					resolve(locked, reserve, PointLedger.returned(reserve, PointReturnReason.EXPIRED, now));
				}
			}
		}
		return locked;
	}

	/** 원본 예약을 종료하는 CAPTURE·RETURN을 기록하고 같은 트랜잭션의 이후 판단에 반영한다. */
	private void resolve(Locked locked, PointLedger reserve, PointLedger resolution) {
		Assert.state(locked.isOpen(reserve), "reservation is already resolved");
		record(locked.account(reserve.getAccountMemberId()), resolution);
		locked.reservations().get(reserve.getAccountMemberId()).resolve(reserve);
	}

	/** 잔액 검증을 먼저 하고 원장을 추가한다. 잔액이 부족하면 INSERT 없이 409다. */
	private void record(PointAccount account, PointLedger entry) {
		account.apply(entry);
		pointLedgerRepository.save(entry);
	}

	private static Long hostId(Recruitment recruitment) {
		return recruitment.getHost().getId();
	}

	/** DATETIME(6)에 맞춰 마이크로초로 자른다. 다른 서비스와 같은 정밀도다. */
	private Instant now() {
		return Instant.now(clock).truncatedTo(ChronoUnit.MICROS);
	}

	/** 업무 트랜잭션에 필요한 계정이 아직 없다. 트랜잭션을 롤백시키고 {@link #executeWithAccounts}가 준비 후 다시 실행한다. */
	private static final class AccountNotPrepared extends RuntimeException {

		private final Long memberId;

		AccountNotPrepared(Long memberId) {
			super(null, null, false, false);
			this.memberId = memberId;
		}

	}

	/** 잠근 계정과 그 계정들의 미종결 예약. {@code now}는 계정 잠금을 모두 얻은 시각이다. */
	private record Locked(Instant now, Map<Long, PointAccount> accounts, Map<Long, Reservations> reservations) {

		PointAccount account(Long memberId) {
			PointAccount account = accounts.get(memberId);
			Assert.state(account != null, "account is not locked");
			return account;
		}

		boolean isOpen(PointLedger reserve) {
			Reservations owner = reservations.get(reserve.getAccountMemberId());
			Assert.state(owner != null, "reservation owner is not locked");
			return owner.isOpen(reserve);
		}

	}

}
