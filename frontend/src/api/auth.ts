/** 인증·회원 API. 계약은 docs/policies/member-policy.md 21장 */
import { ApiError, apiRequest } from './client';

export interface Member {
  memberId: number;
  email: string;
  emailVerified: boolean;
  nickname: string;
}

export interface SignupRequest {
  email: string;
  password: string;
  nickname: string;
}

export interface SignupResponse {
  memberId: number;
  email: string;
  nickname: string;
}

export interface LoginResponse {
  memberId: number;
}

/** 가입해도 로그인되지 않는다. */
export function signup(request: SignupRequest, signal?: AbortSignal) {
  // 비회원 전용 요청. 토큰이 거부되면 새 토큰으로 1회 다시 보낸다(로그인 상태면 서버가 403 ACCESS_DENIED).
  return apiRequest<SignupResponse>('/auth/signup', { method: 'POST', json: request, signal, csrfRetry: 'always' });
}

/** 서버 계약상 폼 인코딩 본문만 받는다. 쿼리 문자열에 자격 증명을 넣지 않는다. */
export function login(email: string, password: string, signal?: AbortSignal) {
  const form = new URLSearchParams();
  form.set('email', email);
  form.set('password', password);
  return apiRequest<LoginResponse>('/auth/login', { method: 'POST', form, signal, csrfRetry: 'always' });
}

/** 토큰 거부는 호출한 쪽(AuthProvider)이 세션을 확인한 뒤 처리한다. */
export function logout() {
  return apiRequest<void>('/auth/logout', { method: 'POST', csrfRetry: 'never', reportUnauthenticated: false });
}

/** 현재 세션의 회원. 비로그인(401 UNAUTHENTICATED)은 null */
export async function fetchMe(signal?: AbortSignal): Promise<Member | null> {
  try {
    return await apiRequest<Member>('/members/me', { signal, reportUnauthenticated: false });
  } catch (error) {
    if (error instanceof ApiError && error.status === 401 && error.code === 'UNAUTHENTICATED') return null;
    throw error;
  }
}
