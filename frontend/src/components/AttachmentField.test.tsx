import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it, vi } from 'vitest';
import { AttachmentField } from './AttachmentField';
import { LIMITS } from '../lib/limits';

describe('AttachmentField', () => {
  it('[JOB-02] Given 사진 0장, When 렌더, Then 개수는 0/{FILE_MAX_COUNT}로 보인다', () => {
    render(
      <AttachmentField
        label="사진"
        listLabel="사진 목록"
        items={[]}
        onPick={() => {}}
        onRemove={() => {}}
      />,
    );

    expect(screen.getByText(`파일 선택 0/${LIMITS.FILE_MAX_COUNT}`)).toBeVisible();
  });

  it('[JOB-02] Given 사진 2장과 오류 1건, When 렌더 후 [삭제], Then 목록에 이름과 오류가 보이고 그 키로 onRemove가 불린다', async () => {
    const onRemove = vi.fn();
    render(
      <AttachmentField
        label="사진"
        listLabel="사진 목록"
        items={[
          { key: 'a', name: 'a.png', error: null },
          { key: 'b', name: 'b.txt', error: '이미지 파일만 올릴 수 있어요.' },
        ]}
        onPick={() => {}}
        onRemove={onRemove}
      />,
    );

    expect(screen.getByRole('list', { name: '사진 목록' })).toBeVisible();
    expect(screen.getByText('이미지 파일만 올릴 수 있어요.')).toBeVisible();

    await userEvent.click(screen.getByRole('button', { name: 'b.txt 삭제' }));

    expect(onRemove).toHaveBeenCalledWith('b');
  });

  it('[JOB-02] Given 파일 입력, When 파일을 고름, Then onPick이 그 파일을 받는다', async () => {
    const onPick = vi.fn();
    render(
      <AttachmentField
        label="사진"
        listLabel="사진 목록"
        items={[]}
        onPick={onPick}
        onRemove={() => {}}
      />,
    );
    const file = new File(['x'], 'a.png', { type: 'image/png' });

    await userEvent.upload(screen.getByLabelText('사진', { selector: 'input' }), file);

    expect(onPick).toHaveBeenCalledWith([file]);
  });
});
