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
    const ok = email === authExamples.demoLogin.email && password === authExamples.demoLogin.password;
    if (!ok) {
      setFailed(true);
      return;
    }
    demo.set({ role: 'MEMBER' });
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
            <Button type="submit" size="lg" block disabled={!email || !password}>
              로그인
            </Button>
          </form>
          <p className={s.switch}>
            아직 계정이 없나요? <Link to="/signup">가입하기</Link>
          </p>

          <DemoHint>
            성공 예시: {authExamples.demoLogin.email} / {authExamples.demoLogin.password}. 다른 값을 넣으면 로그인 실패 오류가 보여요.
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

  const emailErr = !tried
    ? undefined
    : !email
      ? '이메일을 입력해 주세요'
      : !EMAIL_RE.test(email)
        ? '이메일 형식을 확인해 주세요'
        : authExamples.takenEmails.includes(email.trim().toLowerCase())
          ? '이미 사용 중인 이메일이에요'
          : undefined;
  const nickErr = !tried
    ? undefined
    : !nickname.trim()
      ? '닉네임을 입력해 주세요'
      : authExamples.takenNicknames.includes(nickname.trim())
        ? '이미 사용 중인 닉네임이에요. 다른 닉네임을 정해 주세요'
        : undefined;
  const pwErr = !tried ? undefined : password.length < 8 ? '비밀번호는 8자 이상으로 정해 주세요' : undefined;

  const submit = (e: FormEvent) => {
    e.preventDefault();
    setTried(true);
    const hasErr =
      !email ||
      !EMAIL_RE.test(email) ||
      authExamples.takenEmails.includes(email.trim().toLowerCase()) ||
      !nickname.trim() ||
      authExamples.takenNicknames.includes(nickname.trim()) ||
      password.length < 8;
    if (hasErr) return;
    demo.set({ role: 'MEMBER' });
    demo.showToast('가입했어요 (프로토타입: 저장되지 않음)');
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
              onChange={(e) => setEmail(e.target.value)}
              placeholder="name@example.com"
              error={emailErr}
              hint="로그인할 때 사용해요"
            />
            <Field
              label="닉네임"
              value={nickname}
              onChange={(e) => setNickname(e.target.value)}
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
