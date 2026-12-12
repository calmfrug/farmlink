type AreaErrorProps = { error: unknown; onRetry: () => void };

export function AreaError({ error, onRetry }: AreaErrorProps) {
  void error;
  void onRetry;
  return <div />;
}
