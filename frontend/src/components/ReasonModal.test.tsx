import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { useState } from 'react';
import { describe, expect, it } from 'vitest';
import { ApiError } from '../api/apiError';
import { ReasonModal } from './ReasonModal';
import { ToastProvider } from './Toast';

function failure(status: number): ApiError {
  return new ApiError({ status, code: null, message: '', fieldErrors: [] });
}

function Host({ error }: { error: ApiError }) {
  const [open, setOpen] = useState(true);
  return open ? (
    <ReasonModal
      title="사유 모달"
      label="사유"
      mode="required"
      confirmLabel="확인"
      pending={false}
      onConfirm={(_reason, options) => options.onError(error)}
      onClose={() => setOpen(false)}
    />
  ) : (
    <p>닫힘</p>
  );
}

async function submitWithReason(error: ApiError) {
  const user = userEvent.setup();
  render(
    <ToastProvider>
      <Host error={error} />
    </ToastProvider>,
  );
  await user.type(await screen.findByLabelText('사유'), '사유를 적었어요');
  await user.click(screen.getByRole('button', { name: '확인' }));
}

describe('ReasonModal', () => {
  it.each([0, 500, 503])(
    '(ID 없음) Given 확인이 status %i로 실패, When [확인], Then 모달이 열려 있고 입력한 사유가 그대로다',
    async (status) => {
      await submitWithReason(failure(status));

      expect(screen.getByRole('dialog')).toBeVisible();
      expect(screen.getByLabelText('사유')).toHaveValue('사유를 적었어요');
    },
  );

  it.each([404, 409])(
    '(ID 없음) Given 확인이 status %i로 실패, When [확인], Then 모달이 닫힌다',
    async (status) => {
      await submitWithReason(failure(status));

      expect(await screen.findByText('닫힘')).toBeVisible();
    },
  );
});
