import { errorView } from '../lib/errors';
import { Button } from './Button';
import { SURFACE_PANEL } from './styles';

type AreaErrorProps = { error: unknown; onRetry: () => void };

export function AreaError({ error, onRetry }: AreaErrorProps) {
  return (
    <div className={SURFACE_PANEL}>
      <p className="text-danger">{errorView(error, 'query').message}</p>
      <Button variant="secondary" className="mt-4" onClick={onRetry}>
        다시 시도
      </Button>
    </div>
  );
}
