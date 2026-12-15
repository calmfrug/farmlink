import { screen, within } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import { AppRoutes } from '../routes/AppRoutes';
import { renderAt } from '../testing/session';

describe('SiteFooter', () => {
  it('(ID 없음) Given 비로그인, When /jobs 렌더, Then 푸터에 데모 안내가 있고 탭 제목이 화면 제목이다', async () => {
    renderAt({ path: '/jobs', session: 'guest', routes: <AppRoutes /> });

    await screen.findByRole('heading', { level: 1, name: '공고 목록' });
    const footer = within(screen.getByRole('contentinfo'));
    expect(footer.getByText('farmlink는 포트폴리오용 데모 서비스예요.')).toBeVisible();
    expect(footer.queryByRole('link')).toBeNull();
    expect(document.title).toBe('공고 목록 | farmlink');
  });

  it('(ID 없음) Given 비로그인, When / 렌더, Then 푸터의 링크가 공고 목록과 구직 글 목록으로 간다', async () => {
    renderAt({ path: '/', session: 'guest', routes: <AppRoutes /> });

    await screen.findByRole('heading', { level: 1 });
    const footer = within(
      within(screen.getByRole('contentinfo')).getByRole('navigation', { name: '사이트 안내' }),
    );
    expect(footer.getByRole('link', { name: '공고 목록' })).toHaveAttribute('href', '/jobs');
    expect(footer.getByRole('link', { name: '구직 글 목록' })).toHaveAttribute('href', '/seekers');
    expect(document.title).toBe('농업 일손 중개 | farmlink');
  });
});
