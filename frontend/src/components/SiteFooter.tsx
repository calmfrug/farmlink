import { Link } from 'react-router-dom';
import { useAuth } from '../auth/useAuth';

type FooterLink = { to: string; label: string };
type FooterGroup = { title: string; links: readonly FooterLink[] };

const FIND_WORK: FooterGroup = {
  title: '작업자',
  links: [
    { to: '/jobs', label: '공고 목록' },
    { to: '/my/applications', label: '내 지원' },
  ],
};
const FIND_WORKERS: FooterGroup = {
  title: '구인자',
  links: [
    { to: '/seekers', label: '구직 글 목록' },
    { to: '/my/jobs', label: '내 공고' },
  ],
};
const ACCOUNT: FooterGroup = {
  title: '계정',
  links: [
    { to: '/my/settlements', label: '정산' },
    { to: '/my/notifications', label: '알림' },
  ],
};

function useGroups(): readonly FooterGroup[] {
  const auth = useAuth();
  if (auth.status !== 'member') {
    return [FIND_WORK, FIND_WORKERS];
  }
  return auth.me.memberType === 'ADMIN' ? [] : [FIND_WORK, FIND_WORKERS, ACCOUNT];
}

export function SiteFooter({ hasLinks = false }: { hasLinks?: boolean }) {
  const groups = useGroups();
  return (
    <footer className="site-footer" role="contentinfo">
      <div>
        <strong className="logo">farmlink</strong>
        <p>농촌 일자리 중개</p>
      </div>
      {hasLinks && groups.length > 0 && (
        <nav aria-label="사이트 안내">
          {groups.map((group) => (
            <div key={group.title}>
              <p>{group.title}</p>
              {group.links.map((link) => (
                <Link key={link.to} to={link.to}>
                  {link.label}
                </Link>
              ))}
            </div>
          ))}
        </nav>
      )}
      <p className="site-footer-note">
        <span>포트폴리오로 만든 데모예요.</span>
        <span>© {new Date().getFullYear()} farmlink</span>
      </p>
    </footer>
  );
}
