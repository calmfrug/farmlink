import { StatusPage } from './StatusPage';

export function NotFound() {
  return (
    <StatusPage title="페이지를 찾을 수 없어요." link={{ to: '/jobs', label: '일자리 찾기' }} />
  );
}
