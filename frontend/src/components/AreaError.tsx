import { ResultSection } from '../../seed-design/ui/result-section';
import { errorView } from '../lib/errors';

type AreaErrorProps = { error: unknown; message?: string; onRetry: () => void };

export function AreaError({ error, message, onRetry }: AreaErrorProps) {
  return (
    <div className="rounded-2xl bg-bg-layer-default py-6">
      <ResultSection
        size="medium"
        title={message ?? errorView(error, 'query').message}
        titleAs="h2"
        primaryActionProps={{ type: 'button', onClick: onRetry, children: '다시 시도' }}
      />
    </div>
  );
}
