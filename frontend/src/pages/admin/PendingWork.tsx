import { Link } from 'react-router-dom';
import { usePendingCounts, type PendingCounts } from '../../api/hooks/useAdminPending';
import { QueryArea } from '../../components/QueryArea';
import { daysAgoText } from '../../lib/date';

const TASKS: readonly {
  key: keyof PendingCounts;
  label: string;
  to: string;
  oldest: (when: string) => string;
}[] = [
  {
    key: 'reports',
    label: '신고',
    to: '/admin/reports?status=RECEIVED',
    oldest: (when) => `가장 오래된 신고는 ${when} 들어왔어요.`,
  },
  {
    key: 'disputes',
    label: '출근 이의',
    to: '/admin/disputes?status=RECEIVED',
    oldest: (when) => `가장 오래된 이의는 ${when} 들어왔어요.`,
  },
  {
    key: 'passwordResets',
    label: '비밀번호 재설정',
    to: '/admin/members?resetRequested=true',
    oldest: (when) => `가장 오래된 요청은 ${when} 들어왔어요.`,
  },
  {
    key: 'blindedJobs',
    label: '가려진 공고',
    to: '/admin/jobs?blinded=true',
    oldest: (when) => `가장 오래된 공고는 ${when} 가려졌어요.`,
  },
  {
    key: 'blindedSeekerPosts',
    label: '가려진 구직 글',
    to: '/admin/seeker-posts?blinded=true',
    oldest: (when) => `가장 오래된 글은 ${when} 가려졌어요.`,
  },
];

function PendingList({ counts }: { counts: PendingCounts }) {
  const total = TASKS.reduce((sum, { key }) => sum + counts[key].count, 0);
  return (
    <>
      <h2>{`처리할 일 ${total}건`}</h2>
      <ul>
        {TASKS.map(({ key, label, to, oldest }) => {
          const { count, oldestAt } = counts[key];
          return (
            <li key={key}>
              <Link to={to}>
                <strong>{count}</strong>
                <b>{label}</b>
                <small>
                  {oldestAt == null ? '기다리는 일이 없어요.' : oldest(daysAgoText(oldestAt))}
                </small>
              </Link>
            </li>
          );
        })}
      </ul>
    </>
  );
}

export function PendingWork() {
  return (
    <section className="pending-work" aria-label="처리할 일">
      <QueryArea query={usePendingCounts()} rows={2}>
        {(counts) => <PendingList counts={counts} />}
      </QueryArea>
    </section>
  );
}
