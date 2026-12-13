import { useLocation } from 'react-router';
import { MobileHeader } from '../components/AppShell';
import { Icon } from '../components/Icon';
import { Button } from '../components/ui';
import L from './layout.module.css';

export function NotFoundPage() {
  return (
    <>
      <MobileHeader back="/" title="" />
      <div className={`${L.page} ${L.narrow}`}>
        <div className={L.empty}>
          <Icon name="alert" size={28} />
          <h2>찾는 모집이 없습니다</h2>
          <p>주소가 바뀌었거나 비공개 모집일 수 있습니다.</p>
          <Button to="/" variant="secondary">
            게시판으로
          </Button>
        </div>
      </div>
    </>
  );
}

/** 비로그인 사용자가 회원 전용 탭에 들어왔을 때. 로그인하면 지금 화면으로 돌아온다. */
export function LoginRequired({ title, message }: { title: string; message: string }) {
  const { pathname, search, hash } = useLocation();
  const next = `?next=${encodeURIComponent(`${pathname}${search}${hash}`)}`;
  return (
    <>
      <MobileHeader title={title} />
      <div className={`${L.page} ${L.narrow}`}>
        <div className={L.empty}>
          <Icon name="lock" size={28} />
          <h2>로그인 후 이용할 수 있습니다</h2>
          <p>{message}</p>
          <Button to={`/login${next}`}>로그인</Button>
          <Button to={`/signup${next}`} variant="quiet">
            처음이면 가입하기
          </Button>
        </div>
      </div>
    </>
  );
}
