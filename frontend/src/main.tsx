import './startFirstScreen';
import { StrictMode } from 'react';
import { createRoot } from 'react-dom/client';
import '@astryxdesign/core/reset.css';
import '@astryxdesign/core/astryx.css';
import 'pretendard/dist/web/variable/pretendardvariable-dynamic-subset.css';
import { Theme } from '@astryxdesign/core/theme';
import App from './App';
import './styles/index.css';
import { farmlinkTheme } from './theme';

const container = document.getElementById('root');

if (!container) {
  throw new Error('index.html에 id가 root인 요소가 없습니다.');
}

createRoot(container).render(
  <StrictMode>
    <Theme theme={farmlinkTheme} mode="light">
      <App />
    </Theme>
  </StrictMode>,
);
