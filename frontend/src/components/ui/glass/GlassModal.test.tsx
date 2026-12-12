import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it, vi } from 'vitest';
import { Button } from '../../Button';
import { GlassModal } from './GlassModal';

describe('GlassModal', () => {
  it('(ID 없음) Given GlassModal 열림, When 렌더와 Esc, Then role="dialog" aria-modal="true"이고 첫 포커스가 취소 버튼이며 Esc로 닫힌다', async () => {
    const user = userEvent.setup();
    const onClose = vi.fn();
    render(
      <GlassModal
        title="공고를 삭제할까요?"
        onClose={onClose}
        actions={
          <Button variant="danger" className="flex-1">
            삭제
          </Button>
        }
      />,
    );
    const dialog = screen.getByRole('dialog', { name: '공고를 삭제할까요?' });

    expect(dialog).toHaveAttribute('aria-modal', 'true');
    expect(screen.getByRole('button', { name: '취소' })).toHaveFocus();

    await user.keyboard('{Escape}');

    expect(onClose).toHaveBeenCalledTimes(1);
  });
});
