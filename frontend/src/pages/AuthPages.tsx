import { useState, type FormEvent, type ReactNode } from 'react';
import { Link, useNavigate } from 'react-router';
import { Brand, MobileHeader } from '../components/AppShell';
import { Button, Callout, Field } from '../components/ui';
import { useDemo } from '../demo/DemoContext';
import { authExamples } from '../mock/sampleData';
import s from './AuthPages.module.css';

const EMAIL_RE = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;

/** 데모 전용 안내: 오류 예시를 바로 채워 볼 수 있다 */
function DemoHint({ children }: { children: ReactNode }) {
  return (
    <div className={s.demoHint}>
      <span className={s.demoTag}>DEMO</span>
      <div>{children}</div>
    </div>
  );
}

export function LoginPage() {
  const navigate = useNavigate();
  const demo = useDemo();
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [failed, setFailed] = useState(false);

  const submit = (e: FormEvent) => {
    e.preventDefault();
    const res = demo.login(email, password);
    if (!res.ok) {
      setFailed(true);
      return;
    }
    demo.showToast('로그인했어요');
    navigate('/');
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
            {failed && (
              <Callout tone="danger" icon="alert" title="이메일 또는 비밀번호를 확인해 주세요">
                입력한 정보와 일치하는 계정이 없어요.
              </Callout>
            )}
            <Field
              label="이메일"
              type="email"
              autoComplete="email"
              inputMode="email"
              value={email}
              onChange={(e) => {
                setEmail(e.target.value);
                setFailed(false);
              }}
              placeholder="name@example.com"
            />
            <Field
              label="비밀번호"
              type="password"
              autoComplete="current-password"
              value={password}
              onChange={(e) => {
                setPassword(e.target.value);
                setFailed(false);
              }}
            />
            <Button type="submit" size="lg" block disabled={!email || !password}>
              로그인
            </Button>
          </form>
          <p className={s.switch}>
            아직 계정이 없나요? <Link to="/signup">가입하기</Link>
          </p>

          <DemoHint>
            기본 계정: {authExamples.demoLogin.email} / {authExamples.demoLogin.password} (새로 가입한 계정으로도 바로 로그인할 수 있어요)
            <div className={s.demoBtns}>
              <button
                type="button"
                onClick={() => {
                  setEmail(authExamples.demoLogin.email);
                  setPassword('wrong-pass');
                  setFailed(true);
                }}
              >
                실패 예시 보기
              </button>
              <button
                type="button"
                onClick={() => {
                  setEmail(authExamples.demoLogin.email);
                  setPassword(authExamples.demoLogin.password);
                  setFailed(false);
                }}
              >
                성공 값 채우기
              </button>
            </div>
          </DemoHint>
        </div>
      </div>
    </>
  );
}

export function SignupPage() {
  const navigate = useNavigate();
  const demo = useDemo();
  const [email, setEmail] = useState('');
  const [nickname, setNickname] = useState('');
  const [password, setPassword] = useState('');
  const [tried, setTried] = useState(false);
  const [serverError, setServerError] = useState<{ field?: 'email' | 'nickname'; message: string } | null>(null);

  const emailErr =
    serverError?.field === 'email'
      ? serverError.message
      : !tried
        ? undefined
        : !email
          ? '이메일을 입력해 주세요'
          : !EMAIL_RE.test(email)
            ? '이메일 형식을 확인해 주세요'
            : undefined;

  const nickErr =
    serverError?.field === 'nickname'
      ? serverError.message
      : !tried
        ? undefined
        : !nickname.trim()
          ? '닉네임을 입력해 주세요'
          : undefined;

  const pwErr = !tried ? undefined : password.length < 8 ? '비밀번호는 8자 이상으로 정해 주세요' : undefined;

  const submit = (e: FormEvent) => {
    e.preventDefault();
    setTried(true);
    setServerError(null);

    if (!email || !EMAIL_RE.test(email) || !nickname.trim() || password.length < 8) return;

    const res = demo.signup({ email, nickname, password });
    if (!res.ok) {
      setServerError({ field: res.field, message: res.error ?? '가입 정보를 확인해 주세요' });
      return;
    }

    demo.showToast(`${nickname.trim()}님, 가입 및 로그인되었어요`);
    navigate('/');
  };

  return (
    <>
      <MobileHeader back="/login" title="가입하기" />
      <div className={s.wrap}>
        <div className={s.card}>
          <div className={s.brandRow}>
            <Brand />
          </div>
          <h1 className={s.title}>미리 시작하기</h1>
          <p className={s.lead}>닉네임은 모집글과 픽업 장소에서 서로를 알아보는 이름이에요. 이메일은 다른 사람에게 보이지 않아요.</p>

          <form className={s.form} onSubmit={submit} noValidate>
            <Field
              label="이메일"
              type="email"
              autoComplete="email"
              inputMode="email"
              value={email}
              onChange={(e) => {
                setEmail(e.target.value);
                if (serverError?.field === 'email') setServerError(null);
              }}
              placeholder="name@example.com"
              error={emailErr}
              hint="로그인할 때 사용해요"
            />
            <Field
              label="닉네임"
              value={nickname}
              onChange={(e) => {
                setNickname(e.target.value);
                if (serverError?.field === 'nickname') setServerError(null);
              }}
              maxLength={12}
              placeholder="예: 4층커피러"
              error={nickErr}
              hint="2~12자"
            />
            <Field
              label="비밀번호"
              type="password"
              autoComplete="new-password"
              value={password}
              onChange={(e) => setPassword(e.target.value)}
              error={pwErr}
              hint="8자 이상"
            />
            <Button type="submit" size="lg" block>
              가입하기
            </Button>
          </form>
          <p className={s.switch}>
            이미 계정이 있나요? <Link to="/login">로그인</Link>
          </p>

          <DemoHint>
            중복 예시: 이메일 {authExamples.takenEmails[0]}, 닉네임 {authExamples.takenNicknames[0]}
            <div className={s.demoBtns}>
              <button
                type="button"
                onClick={() => {
                  setEmail(authExamples.takenEmails[0]);
                  setNickname(authExamples.takenNicknames[0]);
                  setPassword('miri12345');
                  setTried(true);
                  setServerError(null);
                }}
              >
                중복 오류 보기
              </button>
            </div>
          </DemoHint>
        </div>
      </div>
    </>
  );
}