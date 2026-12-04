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
  // 계정 전제가 없는 비회원 전용 요청. 로그인된 세션이면 서버가 403 ACCESS_DENIED로 거부한다.
  return apiRequest<SignupResponse>('/auth/signup', { method: 'POST', json: request, signal, anyAccount: true });
}

/** 서버 계약상 폼 인코딩 본문만 받는다. 쿼리 문자열에 자격 증명을 넣지 않는다. */
export function login(email: string, password: string, signal?: AbortSignal) {
  const form = new URLSearchParams();
  form.set('email', email);
  form.set('password', password);
  return apiRequest<LoginResponse>('/auth/login', { method: 'POST', form, signal, anyAccount: true });
}

/**
 * 로그아웃을 시작한 회원의 세션일 때만 보낸다. 다른 계정으로 바뀌었으면 보내지 않는다(ACCOUNT_CHANGED,
 * 또는 거부된 403 INVALID_CSRF_TOKEN). 이미 세션이 끝났으면 401 UNAUTHENTICATED.
 */
export function logout() {
  return apiRequest<void>('/auth/logout', { method: 'POST', reportUnauthenticated: false });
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

/** 본인 닉네임 변경. 성공 응답은 `GET /members/me`와 같다. 중복은 409 DUPLICATE_NICKNAME, 규칙 위반은 400 INVALID_NICKNAME */
export function changeNickname(nickname: string) {
  return apiRequest<Member>('/members/me/nickname', { method: 'PATCH', json: { nickname } });
}
