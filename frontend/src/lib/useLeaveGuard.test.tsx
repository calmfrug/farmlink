import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { useState } from 'react';
import { Link, RouterProvider, createMemoryRouter } from 'react-router-dom';
import { describe, expect, it } from 'vitest';
import { useLeaveGuard } from './useLeaveGuard';

function FormPage({ mode }: { mode?: 'create' | 'edit' }) {
  const [value, setValue] = useState('');
  const leaveDialog = useLeaveGuard(value !== '', mode);
  return (
    <form>
      <input aria-label="제목" value={value} onChange={(event) => setValue(event.target.value)} />
      <Link to="/other">나가기 링크</Link>
      {leaveDialog}
    </form>
  );
}

function renderForm(mode?: 'create' | 'edit') {
  const router = createMemoryRouter(
    [
      { path: '/form', element: <FormPage {...(mode === undefined ? {} : { mode })} /> },
      { path: '/other', element: <p>다른 화면</p> },
    ],
    { initialEntries: ['/form'] },
  );
  render(<RouterProvider router={router} />);
}

describe('useLeaveGuard', () => {
  it('(ID 없음) Given 바뀐 값이 있는 폼, When 나가려 함, Then "작성을 그만할까요?"가 뜨고 [계속 쓰기]는 머무르고 [나가기]는 이동한다', async () => {
    const user = userEvent.setup();
    renderForm();
    await user.type(screen.getByLabelText('제목'), '사과');

    await user.click(screen.getByRole('link', { name: '나가기 링크' }));

    const dialog = screen.getByRole('alertdialog', { name: '작성을 그만할까요?' });
    expect(dialog).toHaveTextContent('지금 나가면 입력한 내용이 지워져요.');

    await user.click(screen.getByRole('button', { name: '계속 쓰기' }));

    expect(screen.queryByRole('alertdialog')).not.toBeInTheDocument();
    expect(screen.getByLabelText('제목')).toHaveValue('사과');

    await user.click(screen.getByRole('link', { name: '나가기 링크' }));
    await user.click(screen.getByRole('button', { name: '나가기' }));

    expect(screen.getByText('다른 화면')).toBeVisible();
  });

  it('(ID 없음) Given 값이 그대로인 폼, When 나가려 함, Then 묻지 않고 이동한다', async () => {
    const user = userEvent.setup();
    renderForm();

    await user.click(screen.getByRole('link', { name: '나가기 링크' }));

    expect(screen.queryByRole('alertdialog')).not.toBeInTheDocument();
    expect(screen.getByText('다른 화면')).toBeVisible();
  });

  it('(ID 없음) Given 수정 화면에서 값이 바뀜, When 나가려 함, Then "수정을 그만할까요?"가 뜬다', async () => {
    const user = userEvent.setup();
    renderForm('edit');
    await user.type(screen.getByLabelText('제목'), '사과');

    await user.click(screen.getByRole('link', { name: '나가기 링크' }));

    expect(screen.getByRole('alertdialog', { name: '수정을 그만할까요?' })).toBeVisible();
  });
});
