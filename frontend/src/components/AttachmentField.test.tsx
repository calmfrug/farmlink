import { render, screen } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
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

    expect(screen.getByRole('button', { name: '파일 선택' })).toHaveTextContent(
      `0/${LIMITS.FILE_MAX_COUNT}`,
    );
  });
});
