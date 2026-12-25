import { act, render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { useState } from 'react';
import { Link, Outlet, RouterProvider, createMemoryRouter } from 'react-router-dom';
import { describe, expect, it } from 'vitest';
import { usePageTitle } from './pageTitle';
import { useScreenMove } from './screenMove';

function Layout() {
  useScreenMove();
  return (
    <>
      <Link to="/next">다음 화면</Link>
      <Link to="/late">늦은 화면</Link>
      <Link to="/untitled">제목 없는 화면</Link>
      <Link to="?page=2">2쪽</Link>
      <main role="main" tabIndex={0}>
        <Outlet />
      </main>
    </>
  );
}

function Titled({ title }: { title: string }) {
  usePageTitle(title);
  return <h1>{title}</h1>;
}

function UntitledPage() {
  usePageTitle('제목 없음');
  return <p>내용</p>;
}

function LatePage() {
  const [ready, setReady] = useState(false);
  return (
    <>
      <input aria-label="먼저 뜬 입력" />
      <button type="button" onClick={() => setReady(true)}>
        받기
      </button>
      {ready && <Titled title="늦은 제목" />}
    </>
  );
}

function setup(path = '/list') {
  const router = createMemoryRouter(
    [
      {
        element: <Layout />,
        children: [
          { path: '/list', element: <Titled key="list" title="목록" /> },
          { path: '/next', element: <Titled key="next" title="다음" /> },
          { path: '/late', element: <LatePage /> },
          { path: '/untitled', element: <UntitledPage /> },
        ],
      },
    ],
    { initialEntries: [path] },
  );
  render(<RouterProvider router={router} useTransitions={false} />);
  const main = screen.getByRole('main');
  main.scrollTop = 500;
  return { router, main, user: userEvent.setup() };
}

const heading = (name: string) => screen.getByRole('heading', { level: 1, name });

describe('화면 이동', () => {
  it('(ID 없음) Given 내려 본 화면, When 링크로 다른 화면에 감, Then 스크롤이 맨 위이고 새 제목에 포커스가 있다', async () => {
    const { main, user } = setup();

    await user.click(screen.getByRole('link', { name: '다음 화면' }));

    expect(main.scrollTop).toBe(0);
    expect(heading('다음')).toHaveFocus();
  });

  it('(ID 없음) Given h1이 없는 화면, When 링크로 감, Then 본문에 포커스가 가고 본문은 탭으로 갈 수 있는 채다', async () => {
    const { main, user } = setup();

    await user.click(screen.getByRole('link', { name: '제목 없는 화면' }));

    expect(main).toHaveFocus();
    expect(main.tabIndex).toBe(0);
  });

  it('(ID 없음) Given 처음 연 화면, When 그림, Then 제목으로 포커스를 옮기지 않는다', () => {
    setup();

    expect(document.body).toHaveFocus();
  });

  it('(ID 없음) Given 내려 본 목록, When 쪽 번호만 바꿈, Then 스크롤과 포커스가 그대로다', async () => {
    const { main, user } = setup();

    await user.click(screen.getByRole('link', { name: '2쪽' }));

    expect(main.scrollTop).toBe(500);
    expect(screen.getByRole('link', { name: '2쪽' })).toHaveFocus();
  });

  it('(ID 없음) Given 다른 화면으로 옮긴 뒤, When 목록이 아닌 화면으로 뒤로 감, Then 스크롤은 맨 위이고 포커스는 옮기지 않는다', async () => {
    const { router, main, user } = setup();
    await user.click(screen.getByRole('link', { name: '다음 화면' }));
    main.scrollTop = 300;

    await act(() => router.navigate(-1));

    expect(heading('목록')).not.toHaveFocus();
    expect(main.scrollTop).toBe(0);
  });

  it('(ID 없음) Given 제목이 늦게 뜨는 화면, When 제목이 나타남, Then 새 화면에서 고른 포커스가 없을 때만 제목으로 옮긴다', async () => {
    const { router, user } = setup();
    await user.click(screen.getByRole('link', { name: '늦은 화면' }));
    act(() => screen.getByRole('button', { name: '받기' }).click());
    expect(heading('늦은 제목')).toHaveFocus();

    await act(() => router.navigate('/list'));
    await act(() => router.navigate('/late'));
    await user.click(screen.getByLabelText('먼저 뜬 입력'));
    act(() => screen.getByRole('button', { name: '받기' }).click());
    expect(screen.getByLabelText('먼저 뜬 입력')).toHaveFocus();
  });
});
