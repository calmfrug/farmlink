import { Link } from 'react-router-dom';
import type { JobCard } from '../../api/hooks/useJobs';
import { useFirstJobs } from '../../api/hooks/useJobs';
import { RowList } from '../../components/RowList';
import { SkeletonRows } from '../../components/Skeleton';
import { todayKst } from '../../lib/date';
import { JobRow } from '../jobs/JobRow';

const MAX_VISIBLE = 6;

function isVisibleJob(job: JobCard): boolean {
  return job.status === 'OPEN' && job.remainingHeadcount >= 1;
}

export function LandingJobs() {
  const query = useFirstJobs({ dateFrom: todayKst(), sort: 'workDateAsc', size: '10' });

  if (query.isLoadingError) {
    return null;
  }

  const jobs = query.data?.content.filter(isVisibleJob).slice(0, MAX_VISIBLE) ?? [];
  if (!query.isPending && jobs.length === 0) {
    return null;
  }

  return (
    <section aria-labelledby="landing-jobs-title" className="landing-jobs">
      <header>
        <h2 id="landing-jobs-title">곧 시작하는 일</h2>
        <Link to="/jobs">전체 보기</Link>
      </header>
      {query.isPending ? (
        <SkeletonRows rows={MAX_VISIBLE} />
      ) : (
        <RowList label="곧 시작하는 일">
          {jobs.map((job) => (
            <JobRow key={job.id} job={job} day={null} isOnLanding />
          ))}
        </RowList>
      )}
    </section>
  );
}
