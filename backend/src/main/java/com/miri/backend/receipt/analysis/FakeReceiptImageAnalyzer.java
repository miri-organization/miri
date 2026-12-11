package com.miri.backend.receipt.analysis;

import java.nio.charset.StandardCharsets;
import java.util.Objects;

/**
 * 외부 호출 없이 고정 fixture를 돌려주는 분석기(계약서 §3 Fake). 개발·시연·테스트용이다.
 *
 * <p>입력 이미지는 읽지 않는다. 인스턴스마다 하나의 {@link Scenario}를 고정해 같은 결과를 돌려주며 전송 증거는 항상
 * {@code NOT_SENT}다. 응답 본문 fixture는 검증하지 않은 모델 응답을 흉내 내므로, 일부는 의도적으로
 * {@link ReceiptExtractionValidator}가 거절하는 형태다. 메뉴·옵션의 실제 유효성(필수 옵션, 미등록 옵션)은 Task
 * 8-4b의 매칭이 판단하므로 여기서는 해당 판단의 입력이 되는 정상 구조의 응답만 준다.
 *
 * <p>Spring 빈 등록은 {@link ReceiptAnalysisConfiguration}이 명시적 설정이 있을 때만 한다.
 */
public final class FakeReceiptImageAnalyzer implements ReceiptImageAnalyzer {

	private final Scenario scenario;

	public FakeReceiptImageAnalyzer(Scenario scenario) {
		this.scenario = Objects.requireNonNull(scenario, "scenario");
	}

	public Scenario scenario() {
		return scenario;
	}

	@Override
	public AnalysisOutcome analyze(ReceiptImageInput input) {
		Objects.requireNonNull(input, "input");
		if (scenario.failureCode != null) {
			return new AnalysisOutcome.Failure(scenario.failureCode, DeliveryEvidence.NOT_SENT);
		}
		return new AnalysisOutcome.Success(scenario.json.getBytes(StandardCharsets.UTF_8), DeliveryEvidence.NOT_SENT);
	}

	@Override
	public boolean external() {
		return false;
	}

	/** 계약서 §3의 8-4 고정 fixture. */
	public enum Scenario {

		/** 계약서의 정상 JSON 예시 */
		NORMAL("""
				{"schemaVersion":1,"coverage":"COMPLETE","lines":[{"kind":"ITEM","rawText":"ICE 카페 아메리카노 2",\
				"rawItemName":"카페 아메리카노","normalizedMenuName":"카페 아메리카노","temperature":"ICE","size":null,\
				"options":[],"quantity":2,"issues":[]}]}"""),

		/** 같은 메뉴·온도·옵션 조합이 여러 줄에 나뉘어 인쇄된 영수증 */
		SAME_COMBINATION_LINES("""
				{"schemaVersion":1,"coverage":"COMPLETE","lines":[\
				{"kind":"ITEM","rawText":"ICE 카페 아메리카노 1","rawItemName":"카페 아메리카노",\
				"normalizedMenuName":"카페 아메리카노","temperature":"ICE","size":null,"options":[],"quantity":1,"issues":[]},\
				{"kind":"ITEM","rawText":"ICE 카페 아메리카노 2","rawItemName":"카페 아메리카노",\
				"normalizedMenuName":"카페 아메리카노","temperature":"ICE","size":null,"options":[],"quantity":2,"issues":[]}]}"""),

		/** 같은 메뉴의 HOT과 ICE가 서로 다른 줄 */
		HOT_ICE_SPLIT("""
				{"schemaVersion":1,"coverage":"COMPLETE","lines":[\
				{"kind":"ITEM","rawText":"HOT 카페 라떼 1","rawItemName":"카페 라떼",\
				"normalizedMenuName":"카페 라떼","temperature":"HOT","size":null,"options":[],"quantity":1,"issues":[]},\
				{"kind":"ITEM","rawText":"ICE 카페 라떼 2","rawItemName":"카페 라떼",\
				"normalizedMenuName":"카페 라떼","temperature":"ICE","size":null,"options":[],"quantity":2,"issues":[]}]}"""),

		/** 필수 옵션이 있는 메뉴에서 옵션이 인쇄되지 않은 줄. 누락 여부는 8-4b가 카탈로그로 판단한다 */
		REQUIRED_OPTION_MISSING("""
				{"schemaVersion":1,"coverage":"COMPLETE","lines":[\
				{"kind":"ITEM","rawText":"아이스티 1","rawItemName":"아이스티",\
				"normalizedMenuName":"아이스티","temperature":null,"size":null,"options":[],"quantity":1,"issues":[]}]}"""),

		/** 카탈로그에 없는 옵션 문자열. 미등록 여부는 8-4b가 카탈로그로 판단한다 */
		UNREGISTERED_OPTION("""
				{"schemaVersion":1,"coverage":"COMPLETE","lines":[\
				{"kind":"ITEM","rawText":"ICE 카페 라떼 1 +코코넛밀크 변경","rawItemName":"카페 라떼",\
				"normalizedMenuName":"카페 라떼","temperature":"ICE","size":null,"options":["코코넛밀크 변경"],\
				"quantity":1,"issues":[]}]}"""),

		/** 수량을 읽지 못해 null로 보고한 줄 */
		QUANTITY_NULL("""
				{"schemaVersion":1,"coverage":"COMPLETE","lines":[\
				{"kind":"ITEM","rawText":"ICE 카페 아메리카노 ?","rawItemName":"카페 아메리카노",\
				"normalizedMenuName":"카페 아메리카노","temperature":"ICE","size":null,"options":[],"quantity":null,\
				"issues":["QUANTITY_UNCLEAR"]}]}"""),

		/** 수량을 문자열로 보고한 잘못된 응답 */
		QUANTITY_STRING("""
				{"schemaVersion":1,"coverage":"COMPLETE","lines":[\
				{"kind":"ITEM","rawText":"ICE 카페 아메리카노 2","rawItemName":"카페 아메리카노",\
				"normalizedMenuName":"카페 아메리카노","temperature":"ICE","size":null,"options":[],"quantity":"2",\
				"issues":[]}]}"""),

		/** 수량을 소수 토큰으로 보고한 잘못된 응답 */
		QUANTITY_DECIMAL("""
				{"schemaVersion":1,"coverage":"COMPLETE","lines":[\
				{"kind":"ITEM","rawText":"ICE 카페 아메리카노 2","rawItemName":"카페 아메리카노",\
				"normalizedMenuName":"카페 아메리카노","temperature":"ICE","size":null,"options":[],"quantity":2.0,\
				"issues":[]}]}"""),

		/** 일부만 판독한 응답. 잘린 영역은 수량 없는 UNREADABLE_REGION 줄이다 */
		PARTIAL("""
				{"schemaVersion":1,"coverage":"PARTIAL","lines":[\
				{"kind":"ITEM","rawText":"ICE 카페 아메리카노 2","rawItemName":"카페 아메리카노",\
				"normalizedMenuName":"카페 아메리카노","temperature":"ICE","size":null,"options":[],"quantity":2,"issues":[]},\
				{"kind":"UNREADABLE_REGION","rawText":null,"rawItemName":null,"normalizedMenuName":null,\
				"temperature":null,"size":null,"options":null,"quantity":null,"issues":["CROPPED_OR_BLURRED"]}]}"""),

		/** 판독 불가 응답 */
		UNREADABLE("""
				{"schemaVersion":1,"coverage":"UNREADABLE","lines":[]}"""),

		/** 한 줄 객체에 quantity 키가 두 번 있는 잘못된 응답 */
		DUPLICATE_KEY("""
				{"schemaVersion":1,"coverage":"COMPLETE","lines":[\
				{"kind":"ITEM","rawText":"ICE 카페 아메리카노 2","rawItemName":"카페 아메리카노",\
				"normalizedMenuName":"카페 아메리카노","temperature":"ICE","size":null,"options":[],"quantity":2,\
				"quantity":1,"issues":[]}]}"""),

		/** 스키마에 없는 price 필드가 있는 잘못된 응답 */
		UNKNOWN_FIELD("""
				{"schemaVersion":1,"coverage":"COMPLETE","lines":[\
				{"kind":"ITEM","rawText":"ICE 카페 아메리카노 2","rawItemName":"카페 아메리카노",\
				"normalizedMenuName":"카페 아메리카노","temperature":"ICE","size":null,"options":[],"quantity":2,\
				"issues":[],"price":9000}]}"""),

		/** 공급자 응답 제한 시간 초과 */
		TIMEOUT(AnalysisFailureCode.TIMEOUT);

		private final String json;

		private final AnalysisFailureCode failureCode;

		Scenario(String json) {
			this.json = json;
			this.failureCode = null;
		}

		Scenario(AnalysisFailureCode failureCode) {
			this.json = null;
			this.failureCode = failureCode;
		}

	}

}
