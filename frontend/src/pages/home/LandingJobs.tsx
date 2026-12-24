import { Grid, GridSpan } from '@astryxdesign/core/Grid';
import { HStack, VStack } from '@astryxdesign/core/Layout';
import { Link } from '@astryxdesign/core/Link';
import { List, ListItem } from '@astryxdesign/core/List';
import { Text } from '@astryxdesign/core/Text';
import { useMediaQuery } from '@astryxdesign/core/hooks';
import type { JobCard } from '../../api/hooks/useJobs';
import { useFirstJobs } from '../../api/hooks/useJobs';
import { SkeletonRows } from '../../components/Skeleton';
import { formatMonthDay, todayKst, weekdayOf } from '../../lib/date';
import { formatWon } from '../../lib/format';
import { LandingHeading } from './LandingHeading';

const MAX_VISIBLE = 4;

function isVisibleJob(job: JobCard): boolean {
  return job.status === 'OPEN' && job.remainingHeadcount >= 1;
}

function detailsOf(job: JobCard): string {
  const work =
    job.workDetail != null && job.workDetail.trim() !== '' ? job.workDetail : job.cropName;
  return job.workDayCount >= 2 ? `${work} ${job.workDayCount}일` : work;
}

function JobItem({ job, isMobile }: { job: JobCard; isMobile: boolean }) {
  const amounts = (
    <>
      <Text size="lg" weight="bold" color="accent" hasTabularNumbers>
        {formatWon(job.dailyWage)}
      </Text>
      <Text color="secondary" hasTabularNumbers>
        {job.remainingHeadcount}자리 남음
      </Text>
    </>
  );
  const wage = isMobile ? (
    <HStack gap={2} align="center" wrap="wrap">
      {amounts}
    </HStack>
  ) : (
    <VStack gap={0} align="end" paddingBlock={1}>
      {amounts}
    </VStack>
  );
  return (
    <ListItem
      label={
        <Grid columns={isMobile ? 5 : 12} gap={2} align="start">
          <VStack paddingBlock={1}>
            <Text size="lg" weight="bold" hasTabularNumbers>
              {formatMonthDay(job.firstWorkDate)}
            </Text>
            <Text size="sm" color="secondary">
              {weekdayOf(job.firstWorkDate)}요일
            </Text>
          </VStack>
          <GridSpan columns={isMobile ? 4 : 9}>
            <VStack gap={1} paddingBlock={1}>
              <Link href={`/jobs/${job.id}`} color="primary" weight="bold" type="large">
                {job.title}
              </Link>
              <HStack gap={2} wrap="wrap">
                <Text color="secondary">{job.regionName}</Text>
                <Text color="secondary">{detailsOf(job)}</Text>
              </HStack>
              {isMobile && wage}
            </VStack>
          </GridSpan>
          {!isMobile && <GridSpan columns={2}>{wage}</GridSpan>}
        </Grid>
      }
    />
  );
}

export function LandingJobs() {
  const isMobile = useMediaQuery('(max-width: 820px)');
  const query = useFirstJobs({ dateFrom: todayKst(), sort: 'workDateAsc', size: '10' });

  if (query.isLoadingError) {
    return null;
  }

  const jobs = query.data?.content.filter(isVisibleJob).slice(0, MAX_VISIBLE) ?? [];
  if (!query.isPending && jobs.length === 0) {
    return null;
  }

  return (
    <VStack
      as="section"
      aria-labelledby="landing-jobs-title"
      gap={4}
      paddingBlock={isMobile ? 6 : 8}
    >
      <HStack justify="between" align="center" gap={4} wrap="wrap">
        <LandingHeading id="landing-jobs-title">곧 시작하는 일자리</LandingHeading>
        <Link href="/jobs" hasUnderline>
          전체 공고
        </Link>
      </HStack>
      {query.isPending ? (
        <SkeletonRows rows={MAX_VISIBLE} />
      ) : (
        <List hasDividers edge="flush">
          {jobs.map((job) => (
            <JobItem key={job.id} job={job} isMobile={isMobile} />
          ))}
        </List>
      )}
    </VStack>
  );
}
