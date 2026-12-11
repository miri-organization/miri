package com.miri.backend.global.error;

import org.springframework.http.HttpStatus;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
@RequiredArgsConstructor
public enum ErrorCode {

	INVALID_INPUT(HttpStatus.BAD_REQUEST, "입력값을 확인해 주세요."),
	INVALID_EXPECTED_ACTOR(HttpStatus.BAD_REQUEST, "요청을 시작한 회원을 확인할 수 없습니다."),
	INVALID_EMAIL(HttpStatus.BAD_REQUEST, "이메일 형식을 확인해 주세요."),
	INVALID_PASSWORD(HttpStatus.BAD_REQUEST, "비밀번호는 8~64자이며 UTF-8 기준 72바이트 이하여야 합니다."),
	INVALID_NICKNAME(HttpStatus.BAD_REQUEST, "닉네임은 2~20자의 한글, 영문, 숫자만 사용할 수 있습니다."),
	LOGIN_FAILED(HttpStatus.UNAUTHORIZED, "이메일 또는 비밀번호를 확인해 주세요."),
	INVALID_RECRUITMENT_TITLE(HttpStatus.BAD_REQUEST, "제목은 1~40자로 입력해 주세요."),
	INVALID_CAFE(HttpStatus.BAD_REQUEST, "선택할 수 없는 카페입니다."),
	INVALID_PICKUP_PLACE(HttpStatus.BAD_REQUEST, "픽업 장소는 1~60자로 입력해 주세요."),
	INVALID_DEADLINE(HttpStatus.BAD_REQUEST, "모집 마감 시간은 현재부터 24시간 이내로 입력해 주세요."),
	INVALID_EXPECTED_RETURN(HttpStatus.BAD_REQUEST, "예상 복귀 시간은 마감 시간 이후 24시간 이내로 입력해 주세요."),
	INVALID_MAX_QUANTITY(HttpStatus.BAD_REQUEST, "최대 주문 수량은 1~30개로 입력해 주세요."),
	INVALID_CANCEL_REASON(HttpStatus.BAD_REQUEST, "취소 사유는 1~200자로 입력해 주세요."),
	INVALID_NOTICE(HttpStatus.BAD_REQUEST, "공지는 1~500자로 입력해 주세요."),
	INVALID_ORDER_ITEMS(HttpStatus.BAD_REQUEST, "주문 품목을 확인해 주세요."),
	INVALID_MENU(HttpStatus.BAD_REQUEST, "주문할 수 없는 메뉴입니다."),
	INVALID_MENU_OPTION(HttpStatus.BAD_REQUEST, "선택할 수 없는 옵션입니다."),
	INVALID_OPTION_SELECTION(HttpStatus.BAD_REQUEST, "옵션 선택 개수를 확인해 주세요."),
	ORDER_PRICE_OUT_OF_RANGE(HttpStatus.BAD_REQUEST, "주문 금액을 계산할 수 없는 메뉴 조합입니다."),
	INVALID_ACTUAL_QUANTITY(HttpStatus.BAD_REQUEST, "주문 수량 이하의 유효한 구매 수량을 입력해 주세요."),
	INVALID_SHORTAGE_REASON(HttpStatus.BAD_REQUEST, "미구매 사유는 줄바꿈 없이 1~100자로 입력해 주세요."),
	INVALID_PURCHASE_TARGET(HttpStatus.BAD_REQUEST, "이 모집의 주문 품목이나 참여자가 아닙니다."),
	INVALID_REQUESTED_AMOUNT(HttpStatus.BAD_REQUEST, "요청 금액은 0~1,000,000원의 정수로 입력해 주세요."),
	INVALID_RECEIPT_IMAGE(HttpStatus.BAD_REQUEST, "손상되었거나 허용 해상도를 벗어난 영수증 이미지입니다."),
	INVALID_RECEIPT_TARGET(HttpStatus.BAD_REQUEST, "수정하거나 검토할 수 없는 영수증 분석 항목입니다."),
	// 보안 필터의 403 응답(JsonAccessDeniedHandler)과 같은 코드와 문구다.
	ACCESS_DENIED(HttpStatus.FORBIDDEN, "접근 권한이 없습니다."),
	CAFE_NOT_FOUND(HttpStatus.NOT_FOUND, "카페를 찾을 수 없습니다."),
	MENU_NOT_FOUND(HttpStatus.NOT_FOUND, "메뉴를 찾을 수 없습니다."),
	RECRUITMENT_NOT_FOUND(HttpStatus.NOT_FOUND, "모집글을 찾을 수 없습니다."),
	RECEIPT_NOT_FOUND(HttpStatus.NOT_FOUND, "영수증을 찾을 수 없습니다."),
	RECEIPT_ANALYSIS_NOT_FOUND(HttpStatus.NOT_FOUND, "영수증 분석을 찾을 수 없습니다."),
	PARTICIPATION_NOT_FOUND(HttpStatus.NOT_FOUND, "참여한 주문이 없습니다."),
	ACCOUNT_CHANGED(HttpStatus.CONFLICT, "로그인한 계정이 바뀌어 요청을 처리하지 않았습니다."),
	RECRUITMENT_NOT_OPEN(HttpStatus.CONFLICT, "모집 중인 모집글만 수정하거나 마감할 수 있습니다."),
	RECRUITMENT_CANNOT_BE_CANCELLED(HttpStatus.CONFLICT, "현재 상태에서는 모집을 취소할 수 없습니다."),
	RECRUITMENT_ENDED(HttpStatus.CONFLICT, "종료된 모집은 수정할 수 없습니다."),
	CAFE_CANNOT_BE_CHANGED(HttpStatus.CONFLICT, "주문이 있는 모집은 카페를 변경할 수 없습니다."),
	MAX_QUANTITY_BELOW_ORDERED(HttpStatus.CONFLICT, "최대 주문 수량은 현재 주문 수량보다 작을 수 없습니다."),
	RECRUITMENT_HAS_PARTICIPANTS(HttpStatus.CONFLICT, "다른 참여자가 있어 픽업 장소를 변경할 수 없습니다."),
	DEADLINE_CANNOT_BE_SHORTENED(HttpStatus.CONFLICT, "다른 참여자가 있어 마감 시간을 앞당길 수 없습니다."),
	ORDER_QUANTITY_EXCEEDED(HttpStatus.CONFLICT, "남은 주문 가능 수량을 초과했습니다."),
	CAFE_NOT_ORDERABLE(HttpStatus.CONFLICT, "판매가 중단된 카페라 주문을 추가할 수 없습니다."),
	RECRUITMENT_NOT_CLOSED(HttpStatus.CONFLICT, "마감된 모집만 구매를 시작할 수 있습니다."),
	NO_OTHER_PARTICIPANTS(HttpStatus.CONFLICT, "다른 참여자가 없어 공동 구매를 시작할 수 없습니다."),
	PURCHASE_NOT_IN_PROGRESS(HttpStatus.CONFLICT, "구매 진행 중인 모집이 아닙니다."),
	PURCHASE_EXCEPTIONS_EXIST(HttpStatus.CONFLICT, "일부 구매 또는 미구매로 기록된 품목이 있습니다. 덮어쓰려면 확인이 필요합니다."),
	PURCHASE_RECORDED(HttpStatus.CONFLICT, "실제 구매 결과가 있어 취소할 수 없습니다."),
	NO_PURCHASE_NOT_CONFIRMED(HttpStatus.CONFLICT, "실제로 구매하지 않았음을 확인해 주세요."),
	AMOUNT_NOT_EDITABLE(HttpStatus.CONFLICT, "요청 금액을 설정할 수 없는 참여자입니다. 담당자 본인은 금액이 없고 전량 미구매 참여자는 0원으로 정해집니다."),
	PURCHASE_NOT_CONFIRMED(HttpStatus.CONFLICT, "구매가 확정된 모집만 픽업을 완료할 수 있습니다."),
	ACTUAL_QUANTITY_UNCONFIRMED(HttpStatus.CONFLICT, "모든 품목의 구매 결과를 확인해 주세요."),
	SHORTAGE_REASON_MISSING(HttpStatus.CONFLICT, "미구매 사유를 입력해 주세요."),
	NOTHING_PURCHASED(HttpStatus.CONFLICT, "실제 구매가 없어 구매를 확정할 수 없습니다. 모집을 취소해 주세요."),
	REQUESTED_AMOUNT_MISSING(HttpStatus.CONFLICT, "자동 계산 금액이 요청 금액 상한(1,000,000원)을 넘는 참여자의 요청 금액을 직접 입력해 주세요."),
	AMOUNT_RECHECK_REQUIRED(HttpStatus.CONFLICT, "구매 수량이 바뀌어 요청 금액을 다시 확인해야 합니다."),
	DUPLICATE_EMAIL(HttpStatus.CONFLICT, "이미 사용 중인 이메일입니다."),
	DUPLICATE_NICKNAME(HttpStatus.CONFLICT, "이미 사용 중인 닉네임입니다."),
	RECEIPT_REVISION_CONFLICT(HttpStatus.CONFLICT, "영수증이 변경되었습니다. 다시 조회해 주세요."),
	RECEIPT_IDEMPOTENCY_CONFLICT(HttpStatus.CONFLICT, "이미 사용한 요청 키의 영수증 정보가 다릅니다."),
	RECEIPT_ANALYSIS_IN_PROGRESS(HttpStatus.CONFLICT, "영수증 분석이 진행 중입니다. 분석이 끝난 뒤 다시 시도해 주세요."),
	RECEIPT_ANALYSIS_NOT_EFFECTIVE(HttpStatus.CONFLICT, "현재 영수증의 최신 분석 결과가 아닙니다. 다시 조회해 주세요."),
	RECEIPT_EDIT_CONFLICT(HttpStatus.CONFLICT, "분석 결과가 이미 변경되었습니다. 다시 조회해 주세요."),
	RECEIPT_REVIEW_REQUIRED(HttpStatus.CONFLICT, "불일치·확인 불가 항목과 미연결 줄을 모두 검토해 주세요."),
	RECEIPT_IMAGE_EXPIRED(HttpStatus.GONE, "영수증 이미지 보관 기간이 지났습니다."),
	RECEIPT_ANALYSIS_EXPIRED(HttpStatus.GONE, "영수증 분석 결과 보관 기간이 지났습니다."),
	RECEIPT_IMAGE_TOO_LARGE(HttpStatus.valueOf(413), "영수증 이미지 또는 요청의 허용 크기를 초과했습니다."),
	UNSUPPORTED_RECEIPT_IMAGE_TYPE(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "JPEG 또는 PNG 영수증 이미지를 보내 주세요."),
	// Spring MVC의 415 응답(GlobalExceptionHandler)과 같은 형식이다.
	UNSUPPORTED_MEDIA_TYPE(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "요청을 처리할 수 없습니다."),
	TOO_MANY_LOGIN_ATTEMPTS(HttpStatus.TOO_MANY_REQUESTS, "로그인 시도 횟수를 초과했습니다. 잠시 후 다시 시도해 주세요."),
	RECEIPT_ANALYSIS_LIMIT_REACHED(HttpStatus.TOO_MANY_REQUESTS, "이 모집의 영수증 분석 요청 횟수를 모두 사용했습니다."),
	INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "요청을 처리하지 못했습니다."),
	RECEIPT_STORAGE_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "영수증 파일을 처리하지 못했습니다. 잠시 후 다시 시도해 주세요."),
	RECEIPT_IMAGE_PROCESSING_BUSY(HttpStatus.SERVICE_UNAVAILABLE, "영수증 이미지 처리 요청이 많습니다. 잠시 후 다시 시도해 주세요."),
	RECEIPT_ANALYSIS_BUSY(HttpStatus.SERVICE_UNAVAILABLE, "영수증 분석 요청을 지금 받을 수 없습니다. 잠시 후 다시 시도해 주세요."),
	SERVICE_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "요청을 처리하지 못했습니다. 잠시 후 다시 시도해 주세요."),

	// Task 9 결제·모의 정산(결제 정책 9장). 결제 필수 모집에서만 발생한다.
	INVALID_PICKUP_ISSUE_REASON(HttpStatus.BAD_REQUEST, "미수령 사유는 1~100자로 줄바꿈 없이 입력해 주세요."),
	PAYMENT_NOT_FOUND(HttpStatus.NOT_FOUND, "결제 정보를 찾을 수 없습니다."),
	SETTLEMENT_NOT_FOUND(HttpStatus.NOT_FOUND, "정산 정보를 찾을 수 없습니다."),
	PAYMENT_NOT_REQUIRED(HttpStatus.CONFLICT, "결제가 필요하지 않은 모집입니다."),
	PAYMENT_NOT_OPEN(HttpStatus.CONFLICT, "구매가 시작되었거나 종료된 모집은 결제할 수 없습니다."),
	HOST_PAYMENT_NOT_ALLOWED(HttpStatus.CONFLICT, "구매 담당자 본인 주문은 결제 대상이 아닙니다."),
	PAYMENT_IN_PROGRESS(HttpStatus.CONFLICT, "결제 승인을 확인하고 있습니다. 잠시 후 다시 확인해 주세요."),
	PAYMENT_ALREADY_COMPLETED(HttpStatus.CONFLICT, "이미 결제를 완료했습니다."),
	PAYMENT_AMOUNT_OUT_OF_RANGE(HttpStatus.CONFLICT, "결제 금액은 100원 이상 1,000,000원 이하여야 합니다."),
	PAYMENT_AMOUNT_MISMATCH(HttpStatus.CONFLICT, "결제 금액이 주문 금액과 다릅니다. 다시 결제해 주세요."),
	PAYMENT_EXPIRED(HttpStatus.CONFLICT, "결제 요청 시간이 지났습니다. 다시 결제해 주세요."),
	PAYMENT_ORDER_CHANGED(HttpStatus.CONFLICT, "결제를 준비한 뒤 주문이 바뀌었습니다. 다시 결제해 주세요."),
	PAYMENT_FAILED(HttpStatus.CONFLICT, "결제가 완료되지 않았습니다. 다시 결제해 주세요."),
	PAYMENT_REJECTED(HttpStatus.CONFLICT, "결제가 승인되지 않았습니다. 다른 결제 수단으로 다시 시도해 주세요."),
	PAYMENT_NOT_CANCELLABLE(HttpStatus.CONFLICT, "구매가 시작되었거나 취소할 결제가 없습니다."),
	PAYMENT_CONFIRMATION_IN_PROGRESS(HttpStatus.CONFLICT, "결제 승인을 확인하고 있는 참여자가 있습니다. 결제 상태를 다시 확인해 주세요."),
	PAYMENT_REFUND_IN_PROGRESS(HttpStatus.CONFLICT, "결제 취소(환불)를 처리하고 있는 참여자가 있습니다. 결제 상태를 다시 확인해 주세요."),
	ORDER_LOCKED_BY_PAYMENT(HttpStatus.CONFLICT, "결제가 진행되었거나 처리 중인 주문은 바꿀 수 없습니다. 결제를 취소한 뒤 다시 시도해 주세요."),
	NO_PAID_PARTICIPANTS(HttpStatus.CONFLICT, "결제를 완료한 참여자가 없어 구매를 시작할 수 없습니다."),
	PARTICIPATION_NOT_PAID(HttpStatus.CONFLICT, "결제하지 않아 구매 대상에서 제외된 참여자입니다."),
	REQUESTED_AMOUNT_EXCEEDS_PAID(HttpStatus.CONFLICT, "요청 금액은 참여자의 결제 금액을 넘을 수 없습니다."),
	SETTLEMENT_NOT_ACTIONABLE(HttpStatus.CONFLICT, "지금은 수령 확인이나 미수령 신고를 할 수 없습니다."),
	PICKUP_ALREADY_CONFIRMED(HttpStatus.CONFLICT, "이미 수령을 확인했습니다."),
	PAYMENT_GATEWAY_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "결제 서비스에 연결하지 못했습니다. 잠시 후 다시 시도해 주세요."),
	PAYMENT_PROVIDER_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "이 결제를 처리한 결제 서비스를 지금 사용할 수 없습니다. 관리자에게 문의해 주세요."),

	// Task 10-1 기여 포인트(feedback-improvement-design §6). 결제 필수 모집의 비담당 신규 참여에서만 발생한다.
	INSUFFICIENT_CONTRIBUTION_POINTS(HttpStatus.CONFLICT, "기여 포인트가 부족해 새로 참여할 수 없습니다."),

	// 일반 거래 신고(Task 10-3)
	TRADE_NOT_FOUND(HttpStatus.NOT_FOUND, "신고할 수 있는 거래를 찾을 수 없습니다."),
	TRADE_REPORT_NOT_ACTIONABLE(HttpStatus.CONFLICT, "지금은 이 거래를 신고할 수 없습니다."),
	TRADE_REPORT_ALREADY_EXISTS(HttpStatus.CONFLICT, "이미 이 거래를 신고했습니다.");

	private final HttpStatus status;

	private final String message;

}
