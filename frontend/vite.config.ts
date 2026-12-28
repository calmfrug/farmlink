import react from '@vitejs/plugin-react';
import { defineConfig } from 'vitest/config';

export default defineConfig({
  plugins: [react()],
  server: {
    // Host 헤더를 바꾸지 않도록 객체 형식으로 쓴다. 문자열 형식은 changeOrigin이 켜진다.
    // Vite는 접두 일치라 끝 슬래시가 없으면 /apixxx도 넘어간다.
    proxy: {
      '/api/': { target: 'http://localhost:8080' },
    },
  },
  test: {
    environment: 'jsdom',
    include: ['{,!(e2e)/**/}*.{test,spec}.?(c|m)[jt]s?(x)'],
    setupFiles: ['./vitest.setup.ts'],
  },
});
