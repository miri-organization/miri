import { defineConfig, loadEnv } from 'vite';
import react from '@vitejs/plugin-react';

export default defineConfig(({ mode }) => {
  // 프록시 대상은 개발 서버 설정이다. VITE_ 접두사가 없으므로 브라우저 번들에 포함되지 않는다.
  // .env 파일과 셸 환경변수를 함께 읽는다(Vite를 frontend 폴더에서 실행하는 기준).
  const env = loadEnv(mode, '.', '');
  const apiTarget = env.MIRI_API_PROXY_TARGET || 'http://localhost:8080';

  return {
    plugins: [react()],
    server: {
      port: 5173,
      // 브라우저는 5173의 같은 출처 /api를 호출하고, Vite가 경로를 유지한 채 Spring으로 전달한다.
      // 세션 쿠키와 CSRF 헤더가 그대로 오가므로 백엔드에 CORS 설정이 필요 없다. (vite preview도 같은 설정을 쓴다)
      proxy: {
        '/api': { target: apiTarget },
      },
    },
  };
});
