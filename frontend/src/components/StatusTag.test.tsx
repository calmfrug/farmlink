import { render, screen } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import { APPLICATION_STATUS, JOB_STATUS } from '../lib/labels';
import { StatusTag } from './StatusTag';

describe('StatusTag', () => {
  it('[UI-STATUS] Given 모집중, 공고 완료, 근무완료, When 렌더, Then 글자가 보이고 끝난 상태는 둘 다 neutral이다', () => {
    render(
      <>
        <StatusTag {...JOB_STATUS.OPEN} />
        <StatusTag {...JOB_STATUS.COMPLETED} />
        <StatusTag {...APPLICATION_STATUS.COMPLETED} />
      </>,
    );

    expect(screen.getByText('모집중')).toHaveClass('tag-success');
    expect(screen.getByText('완료')).toHaveClass('tag-neutral');
    expect(screen.getByText('근무완료')).toHaveClass('tag-neutral');
  });
});
