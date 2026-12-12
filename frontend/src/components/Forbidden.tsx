import { StatusPage } from './StatusPage';

const HOME_LINK = {
  user: { to: '/jobs', label: '공고 검색' },
  admin: { to: '/admin', label: '대시보드' },
} as const;

export function Forbidden({ home }: { home: keyof typeof HOME_LINK }) {
  return <StatusPage title="접근 권한이 없습니다." link={HOME_LINK[home]} />;
}
