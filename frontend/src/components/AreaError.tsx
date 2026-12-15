import { EmptyState } from '@astryxdesign/core/EmptyState';
import { errorView } from '../lib/errors';
import { Button } from './Button';

type AreaErrorProps = { error: unknown; message?: string; onRetry: () => void };

export function AreaError({ error, message, onRetry }: AreaErrorProps) {
  return (
    <EmptyState
      title={message ?? errorView(error, 'query').message}
      headingLevel={2}
      actions={<Button onClick={onRetry}>다시 시도</Button>}
    />
  );
}
