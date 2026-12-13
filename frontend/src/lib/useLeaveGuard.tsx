import type { ReactNode } from 'react';
import { useBlocker } from 'react-router-dom';
import { isSessionEnding } from '../api/client';
import { Modal } from '../components/Modal';
import { Button } from '../components/Button';

const TITLE = { create: '작성을 그만할까요?', edit: '수정을 그만할까요?' } as const;

export function useLeaveGuard(dirty: boolean, mode: 'create' | 'edit' = 'create'): ReactNode {
  const blocker = useBlocker(
    ({ currentLocation, nextLocation }) =>
      dirty && !isSessionEnding() && currentLocation.pathname !== nextLocation.pathname,
  );
  if (blocker.state !== 'blocked') {
    return null;
  }
  return (
    <Modal
      title={TITLE[mode]}
      description="지금 나가면 입력한 내용이 지워져요."
      cancelLabel="계속 쓰기"
      onClose={blocker.reset}
      actions={
        <Button variant="danger" className="flex-1" onClick={blocker.proceed}>
          나가기
        </Button>
      }
    />
  );
}
