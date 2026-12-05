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
	// 보안 필터의 403 응답(JsonAccessDeniedHandler)과 같은 코드와 문구다.
	ACCESS_DENIED(HttpStatus.FORBIDDEN, "접근 권한이 없습니다."),
	CAFE_NOT_FOUND(HttpStatus.NOT_FOUND, "카페를 찾을 수 없습니다."),
	MENU_NOT_FOUND(HttpStatus.NOT_FOUND, "메뉴를 찾을 수 없습니다."),
	RECRUITMENT_NOT_FOUND(HttpStatus.NOT_FOUND, "모집글을 찾을 수 없습니다."),
	RECEIPT_NOT_FOUND(HttpStatus.NOT_FOUND, "영수증을 찾을 수 없습니다."),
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
	AMOUNT_NOT_EDITABLE(HttpStatus.CONFLICT, "요청 금액을 설정할 수 없는 참여자입니다. 담당자 본인과 전량 미구매 참여자는 금액을 입력하지 않습니다."),
	PURCHASE_NOT_CONFIRMED(HttpStatus.CONFLICT, "구매가 확정된 모집만 픽업을 완료할 수 있습니다."),
	ACTUAL_QUANTITY_UNCONFIRMED(HttpStatus.CONFLICT, "모든 품목의 구매 결과를 확인해 주세요."),
	SHORTAGE_REASON_MISSING(HttpStatus.CONFLICT, "미구매 사유를 입력해 주세요."),
	NOTHING_PURCHASED(HttpStatus.CONFLICT, "실제 구매가 없어 구매를 확정할 수 없습니다. 모집을 취소해 주세요."),
	REQUESTED_AMOUNT_MISSING(HttpStatus.CONFLICT, "참여자별 요청 금액을 입력해 주세요."),
	AMOUNT_RECHECK_REQUIRED(HttpStatus.CONFLICT, "구매 수량이 바뀌어 요청 금액을 다시 확인해야 합니다."),
	DUPLICATE_EMAIL(HttpStatus.CONFLICT, "이미 사용 중인 이메일입니다."),
	DUPLICATE_NICKNAME(HttpStatus.CONFLICT, "이미 사용 중인 닉네임입니다."),
	RECEIPT_REVISION_CONFLICT(HttpStatus.CONFLICT, "영수증이 변경되었습니다. 다시 조회해 주세요."),
	RECEIPT_IDEMPOTENCY_CONFLICT(HttpStatus.CONFLICT, "이미 사용한 요청 키의 영수증 정보가 다릅니다."),
	RECEIPT_IMAGE_EXPIRED(HttpStatus.GONE, "영수증 이미지 보관 기간이 지났습니다."),
	RECEIPT_IMAGE_TOO_LARGE(HttpStatus.valueOf(413), "영수증 이미지 또는 요청의 허용 크기를 초과했습니다."),
	UNSUPPORTED_RECEIPT_IMAGE_TYPE(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "JPEG 또는 PNG 영수증 이미지를 보내 주세요."),
	// Spring MVC의 415 응답(GlobalExceptionHandler)과 같은 형식이다.
	UNSUPPORTED_MEDIA_TYPE(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "요청을 처리할 수 없습니다."),
	TOO_MANY_LOGIN_ATTEMPTS(HttpStatus.TOO_MANY_REQUESTS, "로그인 시도 횟수를 초과했습니다. 잠시 후 다시 시도해 주세요."),
	INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "요청을 처리하지 못했습니다."),
	RECEIPT_STORAGE_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "영수증 파일을 처리하지 못했습니다. 잠시 후 다시 시도해 주세요."),
	RECEIPT_IMAGE_PROCESSING_BUSY(HttpStatus.SERVICE_UNAVAILABLE, "영수증 이미지 처리 요청이 많습니다. 잠시 후 다시 시도해 주세요."),
	SERVICE_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "요청을 처리하지 못했습니다. 잠시 후 다시 시도해 주세요.");

	private final HttpStatus status;

	private final String message;

}
