import { StrictMode } from 'react';
import { createRoot } from 'react-dom/client';
import 'pretendard/dist/web/variable/pretendardvariable-dynamic-subset.css';
import '@seed-design/css/base.css';
import './styles/seed-theme.css';
import App from './App';
import './index.css';
import './styles/glass.css';

const container = document.getElementById('root');

if (!container) {
  throw new Error('index.html에 id가 root인 요소가 없습니다.');
}

createRoot(container).render(
  <StrictMode>
    <App />
  </StrictMode>,
);
