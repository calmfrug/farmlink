import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it, vi } from 'vitest';
import { Button } from './Button';
import { Modal } from './Modal';

describe('Modal', () => {
  it('(ID 없음) Given 삭제 확인 창, When 바깥을 누름, Then 창이 그대로이고, When Esc, Then 닫히고 요청을 보내지 않는다', async () => {
    const user = userEvent.setup();
    const onClose = vi.fn();
    const onDelete = vi.fn();
    render(
      <Modal
        title="공고를 삭제할까요?"
        cancelLabel="닫기"
        onClose={onClose}
        action={{ label: '삭제', destructive: true, onAction: onDelete }}
      />,
    );

    await user.click(screen.getByRole('alertdialog'));

    expect(screen.getByRole('alertdialog', { name: '공고를 삭제할까요?' })).toBeVisible();
    expect(onClose).not.toHaveBeenCalled();

    await user.keyboard('{Escape}');

    expect(onClose).toHaveBeenCalledTimes(1);
    expect(onDelete).not.toHaveBeenCalled();
  });

  it('(ID 없음) Given 입력이 있는 창, When 바깥을 누름, Then 창이 그대로이고, When Esc, Then 닫힌다', async () => {
    const user = userEvent.setup();
    const onClose = vi.fn();
    render(
      <Modal title="사유를 입력하세요" onClose={onClose} actions={<Button>확인</Button>}>
        <input aria-label="사유" />
      </Modal>,
    );

    await user.click(screen.getByRole('dialog'));

    expect(screen.getByRole('dialog', { name: '사유를 입력하세요' })).toBeVisible();
    expect(onClose).not.toHaveBeenCalled();

    await user.keyboard('{Escape}');

    expect(onClose).toHaveBeenCalledTimes(1);
  });

  it('(ID 없음) Given 요청 중(closeDisabled), When Esc, Then 닫히지 않는다', async () => {
    const user = userEvent.setup();
    const onClose = vi.fn();
    render(<Modal title="삭제할까요?" closeDisabled onClose={onClose} />);

    await user.keyboard('{Escape}');

    expect(onClose).not.toHaveBeenCalled();
  });

  it('(ID 없음) Given 입력 창에 안내 문구, When 렌더, Then 창의 접근 가능한 설명이 그 문구다', () => {
    render(
      <Modal title="탈퇴할까요?" description="되돌릴 수 없어요." onClose={vi.fn()}>
        <p>본문</p>
      </Modal>,
    );

    expect(screen.getByRole('dialog', { name: '탈퇴할까요?' })).toHaveAccessibleDescription(
      '되돌릴 수 없어요.',
    );
  });
});
