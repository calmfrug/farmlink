import type { UseMutationResult } from '@tanstack/react-query';
import { useState } from 'react';
import { Button } from './Button';
import { Modal } from './Modal';

export function UnblindButton({ unblind }: { unblind: UseMutationResult<unknown, Error, void> }) {
  const [open, setOpen] = useState(false);
  const close = () => setOpen(false);
  return (
    <>
      <Button variant="secondary" size="sm" onClick={() => setOpen(true)}>
        다시 보이기
      </Button>
      {open && (
        <Modal
          title="글을 다시 보이게 할까요?"
          description="검색과 상세에 다시 나와요. 이 글은 신고가 더 들어와도 자동으로 가려지지 않아요."
          cancelLabel="닫기"
          closeDisabled={unblind.isPending}
          onClose={close}
          action={{
            label: '다시 보이기',
            pending: unblind.isPending,
            onAction: () => unblind.mutate(undefined, { onSettled: close }),
          }}
        />
      )}
    </>
  );
}
