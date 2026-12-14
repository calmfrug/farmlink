import { StatusPage } from './StatusPage';

const HOME_LINK = {
  user: { to: '/jobs', label: '일자리 찾기' },
  admin: { to: '/admin', label: '대시보드' },
} as const;

export function Forbidden({ home }: { home: keyof typeof HOME_LINK }) {
  return <StatusPage title="접근 권한이 없어요." link={HOME_LINK[home]} />;
}
