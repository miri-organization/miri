package com.miri.backend.receipt.analysis;

import java.util.List;
import java.util.Objects;

/**
 * 추출된 영수증 한 줄(계약서 §3 JSON Schema V1의 {@code line}).
 *
 * <p>레코드 구성 요소는 모델이 보고한 <b>원본 값</b>이다. 최초본({@code INITIAL}) 저장과 담당자 검토에는 원본을
 * 그대로 쓴다. 매칭·합산에는 {@code usable*} 메서드의 값만 쓴다. 같은 필드의 불확실 이슈가 함께 있으면 원본은
 * 보존하되 사용 가능 값은 {@code null}이다(계약서 §3). {@code null}은 "쓸 수 있는 판독값이 없음"을 뜻하며 기본값으로
 * 대체하지 않는다. 기본 수량 1이나 필수 옵션 기본값을 채우지 않는다.
 *
 * <table>
 * <caption>불확실 이슈와 사용이 제한되는 값</caption>
 * <tr><th>이슈</th><th>사용 가능 값이 null이 되는 필드</th></tr>
 * <tr><td>{@code NAME_UNCLEAR}</td><td>{@code normalizedMenuName}</td></tr>
 * <tr><td>{@code TEMPERATURE_UNCLEAR}</td><td>{@code temperature}</td></tr>
 * <tr><td>{@code SIZE_UNCLEAR}</td><td>{@code size}</td></tr>
 * <tr><td>{@code OPTIONS_UNCLEAR}, {@code OPTION_ATTACHMENT_UNCLEAR}</td><td>{@code options}</td></tr>
 * <tr><td>{@code QUANTITY_UNCLEAR}</td><td>{@code quantity}</td></tr>
 * <tr><td>{@code CROPPED_OR_BLURRED}</td><td>특정 필드가 없어 값을 지우지 않는다. 줄 단위 판단은 Task 8-4b가 한다</td></tr>
 * </table>
 *
 * <p>{@code UNASSIGNED_OPTION}과 {@code UNREADABLE_REGION}의 최초 할당 가능 수량은 모델 보고와 관계없이 {@code null}이다.
 * {@code rawText}와 {@code rawItemName}은 근거 원문으로만 보존한다. {@code options}의 {@code []}는 관찰된 추가 옵션이
 * 없음, {@code null}은 옵션 소속이나 내용이 불명확함을 뜻한다. 범위·근거 원문 조건은 검증기가 보장하며, 직접 생성한
 * 줄은 검증되지 않은 값이다. 검증 완료 줄은 {@link ExtractionValidationResult.Valid}에서 꺼낸다. {@code toString()}은
 * 영수증 원문을 출력하지 않는다.
 *
 * @param kind 줄 종류
 * @param rawText 이미지에서 읽은 줄 원문. 1~500자 또는 null
 * @param rawItemName 원문의 품목명 부분. 1~160자 또는 null
 * @param normalizedMenuName 후보 생성용 정규화 이름. 1~160자 또는 null
 * @param temperature 온도. null은 미표기
 * @param size 사이즈 표기. null은 미표기
 * @param options 옵션 문자열 0~16개(각 1~100자) 또는 null
 * @param quantity 1~999 또는 미확인 null
 * @param issues 중복 없는 판독 이슈. 모델이 보고한 순서를 유지한다
 */
public record ExtractedLineV1(Kind kind, String rawText, String rawItemName, String normalizedMenuName,
		Temperature temperature, String size, List<String> options, Integer quantity, List<Issue> issues) {

	public static final int MAX_RAW_TEXT_LENGTH = 500;

	public static final int MAX_TEXT_LENGTH = 160;

	public static final int MAX_OPTIONS = 16;

	public static final int MAX_OPTION_LENGTH = 100;

	public static final int MIN_QUANTITY = 1;

	public static final int MAX_QUANTITY = 999;

	public ExtractedLineV1 {
		Objects.requireNonNull(kind, "kind");
		options = options == null ? null : List.copyOf(options);
		issues = List.copyOf(issues);
	}

	public boolean hasIssue(Issue issue) {
		return issues.contains(issue);
	}

	public String usableNormalizedMenuName() {
		return hasIssue(Issue.NAME_UNCLEAR) ? null : normalizedMenuName;
	}

	public Temperature usableTemperature() {
		return hasIssue(Issue.TEMPERATURE_UNCLEAR) ? null : temperature;
	}

	public String usableSize() {
		return hasIssue(Issue.SIZE_UNCLEAR) ? null : size;
	}

	public List<String> usableOptions() {
		return hasIssue(Issue.OPTIONS_UNCLEAR) || hasIssue(Issue.OPTION_ATTACHMENT_UNCLEAR) ? null : options;
	}

	public Integer usableQuantity() {
		return kind != Kind.ITEM || hasIssue(Issue.QUANTITY_UNCLEAR) ? null : quantity;
	}

	@Override
	public String toString() {
		return "ExtractedLineV1[kind=" + kind + ", issues=" + issues + "]";
	}

	public enum Kind {

		ITEM,

		UNASSIGNED_OPTION,

		UNREADABLE_REGION

	}

	public enum Temperature {

		HOT,

		ICE

	}

	public enum Issue {

		NAME_UNCLEAR,

		TEMPERATURE_UNCLEAR,

		SIZE_UNCLEAR,

		OPTIONS_UNCLEAR,

		QUANTITY_UNCLEAR,

		OPTION_ATTACHMENT_UNCLEAR,

		CROPPED_OR_BLURRED

	}

}
