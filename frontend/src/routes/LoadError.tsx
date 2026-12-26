import { Button } from '../components/Button';
import { StatusMessage } from '../components/StatusPage';

export function LoadError() {
  return (
    <StatusMessage title="화면을 불러오지 못했어요.">
      <Button variant="secondary" onClick={() => window.location.reload()}>
        새로고침
      </Button>
    </StatusMessage>
  );
}
