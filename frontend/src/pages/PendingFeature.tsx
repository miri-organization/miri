import { MobileHeader } from '../components/AppShell';
import { Icon } from '../components/Icon';
import { Button } from '../components/ui';
import L from './layout.module.css';

/**
 * 아직 API에 연결하지 않은 화면. 실제 사용자에게 샘플 데이터·샘플 링크·저장되지 않는 성공 안내를 보여 주지 않는다.
 * 기존 프로토타입 화면은 각 파일의 `*Prototype`으로 남겨 두고 연동 Task에서 옮긴다.
 */
export function PendingFeature({
  title,
  heading,
  message,
  back = '/',
  backLabel = '게시판으로',
}: {
  title: string;
  heading: string;
  message: string;
  back?: string;
  backLabel?: string;
}) {
  return (
    <>
      <MobileHeader back={back} title={title} />
      <div className={`${L.page} ${L.narrow}`}>
        <div className={L.empty}>
          <Icon name="clock" size={28} />
          <h2>{heading}</h2>
          <p>{message}</p>
          <Button to={back} variant="secondary">
            {backLabel}
          </Button>
        </div>
      </div>
    </>
  );
}
