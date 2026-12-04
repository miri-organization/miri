import { useRef, useState, type FormEvent } from 'react';
import { Link, useLocation, useNavigate, useSearchParams } from 'react-router';
import { signup } from '../api/auth';
import { ApiError, errorMessage } from '../api/client';
import { safeNextPath, useAuth } from '../auth/AuthContext';
import { Brand, MobileHeader } from '../components/AppShell';
import { useToast } from '../components/toast';
import { Button, Callout, Field } from '../components/ui';
import s from './AuthPages.module.css';

/** 로그인 후 돌아갈 화면을 로그인·가입 화면 사이에서 유지한다 */
function useNextQuery() {
  const [params] = useSearchParams();
  const next = safeNextPath(params.get('next'));
  return next ? `?next=${encodeURIComponent(next)}` : '';
}

interface LoginLocationState {
  /** 가입 직후 로그인 화면으로 넘어왔을 때의 이메일. 비밀번호는 넘기지 않는다. */
  signedUpEmail?: string;
}

function formatWait(seconds: number) {
  if (seconds < 60) return `${seconds}초`;
  return `${Math.ceil(seconds / 60)}분`;
}

function loginErrorView(error: unknown): { title: string; body: string } {
  if (error instanceof ApiError) {
    switch (error.code) {
      case 'LOGIN_FAILED':
        return { title: '이메일 또는 비밀번호를 확인해 주세요', body: '입력한 정보와 일치하는 계정이 없어요.' };
      case 'TOO_MANY_LOGIN_ATTEMPTS':
        return {
          title: '로그인 시도가 너무 많아요',
          body:
            error.retryAfterSeconds !== null
              ? `${formatWait(error.retryAfterSeconds)} 뒤에 다시 시도해 주세요.`
              : '잠시 후 다시 시도해 주세요.',
        };
      case 'NETWORK_ERROR':
        return { title: '서버에 연결하지 못했어요', body: '네트워크 상태를 확인하고 다시 시도해 주세요.' };
    }
  }
  return { title: '로그인하지 못했어요', body: errorMessage(error) };
}

export function LoginPage() {
  const { login } = useAuth();
  const { showToast } = useToast();
  const location = useLocation();
  const nextQuery = useNextQuery();
  const signedUpEmail = (location.state as LoginLocationState | null)?.signedUpEmail;
  const [email, setEmail] = useState(signedUpEmail ?? '');
  const [password, setPassword] = useState('');
  const [error, setError] = useState<{ title: string; body: string } | null>(null);
  const [submitting, setSubmitting] = useState(false);
  // 같은 틱의 연속 클릭·Enter도 막는다(상태 반영 전에 두 번 호출될 수 있음).
  const inFlight = useRef(false);

  const submit = async (e: FormEvent) => {
    e.preventDefault();
    if (inFlight.current || !email || !password) return;
    inFlight.current = true;
    setSubmitting(true);
    setError(null);
    try {
      await login(email, password);
      showToast('로그인했어요');
      // 화면 이동은 GuestOnly가 맡는다(?next= 또는 게시판).
    } catch (err) {
      setError(loginErrorView(err));
    } finally {
      inFlight.current = false;
      setSubmitting(false);
    }
  };

  return (
    <>
      <MobileHeader back="/" title="로그인" />
      <div className={s.wrap}>
        <div className={s.card}>
          <div className={s.brandRow}>
            <Brand />
          </div>
          <h1 className={s.title}>다시 오셨네요</h1>
          <p className={s.lead}>이메일로 로그인하고 공동 주문에 참여하세요.</p>

          <form className={s.form} onSubmit={submit} noValidate>
            {signedUpEmail && !error && (
              <Callout tone="success" icon="check" title="가입이 완료됐어요">
                가입한 이메일과 비밀번호로 로그인해 주세요.
              </Callout>
            )}
            {error && (
              <Callout tone="danger" icon="alert" title={error.title}>
                {error.body}
              </Callout>
            )}
            <Field
              label="이메일"
              type="email"
              autoComplete="email"
              inputMode="email"
              value={email}
              onChange={(e) => setEmail(e.target.value)}
              placeholder="name@example.com"
            />
            <Field
              label="비밀번호"
              type="password"
              autoComplete="current-password"
              value={password}
              onChange={(e) => setPassword(e.target.value)}
            />
            <Button type="submit" size="lg" block disabled={!email || !password || submitting} aria-busy={submitting}>
              {submitting ? '로그인 중…' : '로그인'}
            </Button>
          </form>
          <p className={s.switch}>
            아직 계정이 없나요? <Link to={`/signup${nextQuery}`}>가입하기</Link>
          </p>
        </div>
      </div>
    </>
  );
}

// ── 회원가입 ─────────────────────────────────────
// 회원 정책 3~5장. 서버가 최종 판단하며, 여기서는 필수값과 길이·문자 규칙만 미리 안내한다.
export const NICKNAME_RE = /^[가-힣A-Za-z0-9]{2,20}$/;
const PASSWORD_MESSAGE = '비밀번호는 8~64자이며 UTF-8 기준 72바이트 이하여야 합니다.';
export const NICKNAME_MESSAGE = '닉네임은 2~20자의 한글, 영문, 숫자만 사용할 수 있습니다.';

type SignupField = 'email' | 'nickname' | 'password';
type SignupErrors = Partial<Record<SignupField, string>>;

function validateSignup(email: string, nickname: string, password: string): SignupErrors {
  const errors: SignupErrors = {};
  if (!email.trim()) errors.email = '이메일을 입력해 주세요';
  const nick = nickname.normalize('NFC');
  if (!nick) errors.nickname = '닉네임을 입력해 주세요';
  else if (!NICKNAME_RE.test(nick)) errors.nickname = NICKNAME_MESSAGE;
  const codePoints = [...password].length;
  const bytes = new TextEncoder().encode(password).length;
  if (!password) errors.password = '비밀번호를 입력해 주세요';
  else if (codePoints < 8 || codePoints > 64 || bytes > 72) errors.password = PASSWORD_MESSAGE;
  return errors;
}

/** 서버 오류 코드를 입력 칸에 연결한다. 칸이 없는 오류는 상단에 표시한다. */
function signupFieldOf(code: string): SignupField | null {
  switch (code) {
    case 'INVALID_EMAIL':
    case 'DUPLICATE_EMAIL':
      return 'email';
    case 'INVALID_NICKNAME':
    case 'DUPLICATE_NICKNAME':
      return 'nickname';
    case 'INVALID_PASSWORD':
      return 'password';
    default:
      return null;
  }
}

export function SignupPage() {
  const navigate = useNavigate();
  const { retry } = useAuth();
  const nextQuery = useNextQuery();
  const [email, setEmail] = useState('');
  const [nickname, setNickname] = useState('');
  const [password, setPassword] = useState('');
  const [errors, setErrors] = useState<SignupErrors>({});
  const [formError, setFormError] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);
  const inFlight = useRef(false);

  // 입력을 고치면 그 칸의 오류를 지운다.
  const edit = (field: SignupField, setter: (v: string) => void) => (value: string) => {
    setter(value);
    setErrors((prev) => (prev[field] ? { ...prev, [field]: undefined } : prev));
  };

  const submit = async (e: FormEvent) => {
    e.preventDefault();
    if (inFlight.current) return;
    const found = validateSignup(email, nickname, password);
    setErrors(found);
    setFormError(null);
    if (Object.values(found).some(Boolean)) return;

    inFlight.current = true;
    setSubmitting(true);
    try {
      // 이메일·닉네임 정규화(공백 제거, 소문자, NFC)는 서버가 한다. 비밀번호는 원문 그대로 보낸다.
      const created = await signup({ email, password, nickname });
      // 가입해도 로그인되지 않는다. 로그인 화면으로 이동하고 이메일만 채워 둔다.
      navigate(`/login${nextQuery}`, { replace: true, state: { signedUpEmail: created.email } satisfies LoginLocationState });
    } catch (err) {
      const field = err instanceof ApiError ? signupFieldOf(err.code) : null;
      if (field) {
        setErrors({ [field]: errorMessage(err) });
      } else if (err instanceof ApiError && err.code === 'ACCESS_DENIED') {
        // 다른 탭에서 이미 로그인한 경우. 상태를 다시 확인하면 GuestOnly가 화면을 옮긴다.
        setFormError('이미 로그인되어 있어 가입할 수 없어요.');
        retry();
      } else {
        setFormError(errorMessage(err));
      }
    } finally {
      inFlight.current = false;
      setSubmitting(false);
    }
  };

  return (
    <>
      <MobileHeader back={`/login${nextQuery}`} title="가입하기" />
      <div className={s.wrap}>
        <div className={s.card}>
          <div className={s.brandRow}>
            <Brand />
          </div>
          <h1 className={s.title}>미리 시작하기</h1>
          <p className={s.lead}>닉네임은 모집글과 픽업 장소에서 서로를 알아보는 이름이에요. 이메일은 다른 사람에게 보이지 않아요.</p>

          <form className={s.form} onSubmit={submit} noValidate>
            {formError && (
              <Callout tone="danger" icon="alert" title="가입하지 못했어요">
                {formError}
              </Callout>
            )}
            <Field
              label="이메일"
              type="email"
              autoComplete="email"
              inputMode="email"
              value={email}
              onChange={(e) => edit('email', setEmail)(e.target.value)}
              placeholder="name@example.com"
              error={errors.email}
              hint="로그인할 때 사용해요"
            />
            <Field
              label="닉네임"
              value={nickname}
              onChange={(e) => edit('nickname', setNickname)(e.target.value)}
              maxLength={20}
              placeholder="예: 4층커피러"
              error={errors.nickname}
              hint="2~20자, 한글·영문·숫자"
            />
            <Field
              label="비밀번호"
              type="password"
              autoComplete="new-password"
              value={password}
              onChange={(e) => edit('password', setPassword)(e.target.value)}
              error={errors.password}
              hint="8~64자"
            />
            <Button type="submit" size="lg" block disabled={submitting} aria-busy={submitting}>
              {submitting ? '가입하는 중…' : '가입하기'}
            </Button>
          </form>
          <p className={s.switch}>
            이미 계정이 있나요? <Link to={`/login${nextQuery}`}>로그인</Link>
          </p>
        </div>
      </div>
    </>
  );
}
