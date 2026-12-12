import { StatusPage } from './StatusPage';

export function NotFound() {
  return (
    <StatusPage title="페이지를 찾을 수 없습니다." link={{ to: '/jobs', label: '공고 검색' }} />
  );
}
