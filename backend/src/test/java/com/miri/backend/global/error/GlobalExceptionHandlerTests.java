package com.miri.backend.global.error;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultMatcher;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

class GlobalExceptionHandlerTests {

	private final MockMvc mockMvc = MockMvcBuilders.standaloneSetup(new FailingController())
			.setControllerAdvice(new GlobalExceptionHandler())
			.build();

	@Test
	void convertsBusinessException() throws Exception {
		mockMvc.perform(get("/unavailable"))
				.andExpectAll(error(503, "SERVICE_UNAVAILABLE", "요청을 처리하지 못했습니다. 잠시 후 다시 시도해 주세요."));
	}

	@Test
	void hidesDetailsOfUnexpectedException() throws Exception {
		mockMvc.perform(get("/unexpected"))
				.andExpectAll(error(500, "INTERNAL_ERROR", "요청을 처리하지 못했습니다."));
	}

	// 잠금 실패만 503이다. 다른 DB 예외는 위의 500으로 남는다.
	@Test
	void convertsLockFailureToServiceUnavailable() throws Exception {
		mockMvc.perform(get("/lock"))
				.andExpectAll(error(503, "SERVICE_UNAVAILABLE", "요청을 처리하지 못했습니다. 잠시 후 다시 시도해 주세요."));
	}

	@Test
	void keepsStatusOfSpringMvcException() throws Exception {
		mockMvc.perform(delete("/unexpected"))
				.andExpectAll(error(405, "METHOD_NOT_ALLOWED", "요청을 처리할 수 없습니다."));
	}

	// 필드를 두 개로 제한하여 예외 메시지, SQL, 스택 트레이스가 포함되지 않았음을 함께 확인한다.
	private static ResultMatcher[] error(int status, String code, String message) {
		return new ResultMatcher[] {
				status().is(status),
				jsonPath("$.code").value(code),
				jsonPath("$.message").value(message),
				jsonPath("$.length()").value(2) };
	}

	@RestController
	static class FailingController {

		@GetMapping("/unavailable")
		void unavailable() {
			throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE);
		}

		@GetMapping("/unexpected")
		void unexpected() {
			throw new DataIntegrityViolationException("could not execute statement [insert into member ...]");
		}

		@GetMapping("/lock")
		void lock() {
			throw new CannotAcquireLockException("Lock wait timeout exceeded");
		}

	}

}
