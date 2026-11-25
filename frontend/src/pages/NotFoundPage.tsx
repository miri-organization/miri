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
          <h2>찾는 모집이 없어요</h2>
          <p>주소가 바뀌었거나 비공개 모집일 수 있어요.</p>
          <Button to="/" variant="secondary">
            게시판으로
          </Button>
        </div>
      </div>
    </>
  );
}

/** 비로그인 사용자가 회원 전용 탭에 들어왔을 때 */
export function LoginRequired({ title, message }: { title: string; message: string }) {
  return (
    <>
      <MobileHeader title={title} />
      <div className={`${L.page} ${L.narrow}`}>
        <div className={L.empty}>
          <Icon name="lock" size={28} />
          <h2>로그인 후 이용할 수 있어요</h2>
          <p>{message}</p>
          <Button to="/login">로그인</Button>
          <Button to="/signup" variant="quiet">
            처음이면 가입하기
          </Button>
        </div>
      </div>
    </>
  );
}
