package com.miri.backend;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;

import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import com.miri.backend.global.security.MemberPrincipal;

public final class ExpectedActorRequests {

	public static final String EXPECTED_ACTOR_HEADER = "X-Miri-Expected-Actor";

	private ExpectedActorRequests() {
	}

	public static RequestPostProcessor asActor(long memberId) {
		return request -> {
			request.addHeader(EXPECTED_ACTOR_HEADER, Long.toString(memberId));
			return authenticatedMember(memberId).postProcessRequest(request);
		};
	}

	public static RequestPostProcessor authenticatedMember(long memberId) {
		return authentication(UsernamePasswordAuthenticationToken.authenticated(new MemberPrincipal(memberId), null,
				AuthorityUtils.createAuthorityList("ROLE_USER")));
	}

	public static RequestPostProcessor expectActor(String actor) {
		return request -> {
			request.addHeader(EXPECTED_ACTOR_HEADER, actor);
			return request;
		};
	}
}
