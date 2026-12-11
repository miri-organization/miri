package com.miri.backend.receipt.analysis;

import static com.miri.backend.receipt.analysis.ExtractionJson.assertViolation;
import static com.miri.backend.receipt.analysis.ExtractionJson.document;
import static com.miri.backend.receipt.analysis.ExtractionJson.emptyLine;
import static com.miri.backend.receipt.analysis.ExtractionJson.json;
import static com.miri.backend.receipt.analysis.ExtractionJson.line;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.miri.backend.receipt.analysis.ExtractedLineV1.Issue;
import com.miri.backend.receipt.analysis.ExtractedLineV1.Kind;
import com.miri.backend.receipt.analysis.ExtractionValidationResult.Invalid;
import com.miri.backend.receipt.analysis.ExtractionValidationResult.Valid;
import com.miri.backend.receipt.analysis.ReceiptExtractionV1.Coverage;
import com.miri.backend.receipt.analysis.ReceiptExtractionValidator.ValidationProof;

/**
 * 검증 완료 결과({@link Valid})는 {@link ReceiptExtractionValidator#validate(byte[])}로만 만들어진다는 생성 경계 회귀
 * 테스트. 독립 검증에서 재현된 우회(직접 만든 DTO를 {@code new Valid(...)}로 감싸기)의 의도를 유지한다.
 */
class ValidResultBoundaryTests {

	// ---- 직접 만든 DTO로 검증 완료 객체를 만들 수 없음 ----

	@ParameterizedTest
	@ValueSource(ints = {-1, 0, 1000})
	void craftedOutOfRangeQuantityCannotBecomeValid(int quantity) {
		ExtractedLineV1 crafted = new ExtractedLineV1(Kind.ITEM, "합성 유자차", "유자차", "유자차", null, null,
				List.of(), quantity, List.of());
		ReceiptExtractionV1 extraction = new ReceiptExtractionV1(1, Coverage.COMPLETE, List.of(crafted));

		assertThatNullPointerException().isThrownBy(() -> new Valid(extraction, null));
		assertViolation(document(line("quantity", quantity)), ExtractionViolation.VALUE_OUT_OF_RANGE);
	}

	@Test
	void craftedUnsupportedSchemaVersionCannotBecomeValid() {
		ReceiptExtractionV1 extraction = new ReceiptExtractionV1(2, Coverage.COMPLETE, List.of(validatedLine()));

		assertThatNullPointerException().isThrownBy(() -> new Valid(extraction, null));
		assertViolation("{\"schemaVersion\":2,\"coverage\":\"COMPLETE\",\"lines\":[" + json(line()) + "]}",
				ExtractionViolation.UNSUPPORTED_VALUE);
	}

	@Test
	void craftedReadingWithoutEvidenceCannotBecomeValid() {
		ExtractedLineV1 crafted = new ExtractedLineV1(Kind.ITEM, null, "유자차", "유자차", null, null, List.of(), 7,
				List.of());
		ReceiptExtractionV1 extraction = new ReceiptExtractionV1(1, Coverage.COMPLETE, List.of(crafted));

		assertThatNullPointerException().isThrownBy(() -> new Valid(extraction, null));
		Map<String, Object> withoutEvidence = emptyLine("ITEM");
		withoutEvidence.put("quantity", 7);
		assertViolation(document(withoutEvidence), ExtractionViolation.MISSING_EVIDENCE);
	}

	@Test
	void reflectiveConstructionWithoutProofFails() throws Exception {
		Constructor<Valid> constructor = Valid.class.getDeclaredConstructor(ReceiptExtractionV1.class,
				ValidationProof.class);
		ReceiptExtractionV1 extraction = new ReceiptExtractionV1(1, Coverage.COMPLETE, List.of(validatedLine()));

		assertThatThrownBy(() -> constructor.newInstance(extraction, null))
			.isInstanceOf(InvocationTargetException.class)
			.hasCauseInstanceOf(NullPointerException.class);
	}

	// ---- 공개 생성 경계 ----

	@Test
	void validHasNoPublicOrProofFreeConstructor() {
		assertThat(Valid.class.isRecord()).isFalse();
		assertThat(Modifier.isFinal(Valid.class.getModifiers())).isTrue();
		assertThat(Valid.class.getDeclaredConstructors()).allSatisfy(constructor -> {
			assertThat(Modifier.isPublic(constructor.getModifiers())).isFalse();
			assertThat(Modifier.isProtected(constructor.getModifiers())).isFalse();
			assertThat(constructor.getParameterTypes()).contains(ValidationProof.class);
		});
		assertThat(Arrays.stream(Valid.class.getDeclaredMethods()).filter(m -> Modifier.isStatic(m.getModifiers())))
			.isEmpty();
	}

	@Test
	void onlyValidatorCanCreateProof() {
		assertThat(Modifier.isFinal(ValidationProof.class.getModifiers())).isTrue();
		assertThat(ValidationProof.class.getDeclaredConstructors())
			.allSatisfy(constructor -> assertThat(Modifier.isPrivate(constructor.getModifiers())).isTrue());
		assertThat(Arrays.stream(ReceiptExtractionValidator.class.getDeclaredFields())
			.filter(field -> field.getType() == ValidationProof.class))
			.allSatisfy(field -> assertThat(Modifier.isPrivate(field.getModifiers())).isTrue());
		for (Class<?> type : List.of(ReceiptExtractionValidator.class, ReceiptExtractionParser.class,
				ExtractionValidationResult.class, Valid.class, Invalid.class, ReceiptExtractionV1.class,
				ExtractedLineV1.class)) {
			for (Method method : type.getDeclaredMethods()) {
				assertThat(method.getReturnType()).as(type.getSimpleName() + "." + method.getName())
					.isNotEqualTo(ValidationProof.class);
			}
		}
	}

	@Test
	void resultTypeIsSealedToValidAndInvalid() {
		assertThat(ExtractionValidationResult.class.isSealed()).isTrue();
		assertThat(ExtractionValidationResult.class.getPermittedSubclasses()).containsExactlyInAnyOrder(Valid.class,
				Invalid.class);
	}

	// ---- 중첩 DTO와 불변성 ----

	@Test
	void validatedNestedValuesCannotBeChanged() {
		byte[] body = json(document(line("options", List.of("샷 추가"), "issues", List.of("SIZE_UNCLEAR"))))
			.getBytes(StandardCharsets.UTF_8);
		Valid valid = (Valid) ReceiptExtractionValidator.validate(body);
		Arrays.fill(body, (byte) ' ');
		ReceiptExtractionV1 extraction = valid.extraction();
		ExtractedLineV1 line = extraction.lines().get(0);

		assertThatThrownBy(() -> extraction.lines().add(line)).isInstanceOf(UnsupportedOperationException.class);
		assertThatThrownBy(() -> extraction.lines().set(0, line)).isInstanceOf(UnsupportedOperationException.class);
		assertThatThrownBy(() -> line.options().add("시럽")).isInstanceOf(UnsupportedOperationException.class);
		assertThatThrownBy(() -> line.issues().add(Issue.NAME_UNCLEAR))
			.isInstanceOf(UnsupportedOperationException.class);
		assertThat(valid.extraction()).isSameAs(extraction);
		assertThat(line.options()).containsExactly("샷 추가");
		assertThat(line.issues()).containsExactly(Issue.SIZE_UNCLEAR);
	}

	// ---- 정상 경로 유지 ----

	@Test
	void validatorStillReturnsEquivalentValidResults() {
		String body = json(document(line(), line("quantity", 999, "issues", List.of("QUANTITY_UNCLEAR"))));
		Valid first = (Valid) ExtractionJson.validate(body);
		Valid second = (Valid) ExtractionJson.validate(body);

		assertThat(first).isEqualTo(second).hasSameHashCodeAs(second);
		assertThat(first.extraction().lines()).extracting(ExtractedLineV1::quantity).containsExactly(2, 999);
		assertThat(first.extraction().lines()).extracting(ExtractedLineV1::usableQuantity).containsExactly(2, null);
		assertThat(first.toString()).doesNotContain("아메리카노");
	}

	private static ExtractedLineV1 validatedLine() {
		return ((Valid) ExtractionJson.validate(document(line()))).extraction().lines().get(0);
	}

}
