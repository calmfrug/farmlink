import { HStack, VStack } from '@astryxdesign/core/Layout';
import { Link } from '@astryxdesign/core/Link';
import { ListItem } from '@astryxdesign/core/List';
import { Heading, Text } from '@astryxdesign/core/Text';
import { Thumbnail } from '@astryxdesign/core/Thumbnail';
import type { JobCard } from '../../api/hooks/useJobs';
import { Badge } from '../../components/Badge';
import { formatRating, formatWon } from '../../lib/format';
import { JOB_STATUS, gradeBadge } from '../../lib/labels';

function workDaysOf(job: JobCard): string {
  const first = job.firstWorkDate ?? '-';
  const count = job.workDayCount ?? 1;
  return count >= 2 ? `${first} 외 ${count - 1}일` : first;
}

export function JobRow({ job }: { job: JobCard }) {
  return (
    <ListItem
      label={
        <HStack gap={4} align="start">
          {typeof job.thumbnailFileId === 'number' ? (
            <Thumbnail src={`/api/files/${job.thumbnailFileId}`} alt="" />
          ) : (
            <Thumbnail />
          )}
          <VStack gap={2}>
            <Text color="secondary" size="sm">
              공고
            </Text>
            <HStack gap={2} align="center" wrap="wrap">
              <Heading level={3}>
                <Link href={`/jobs/${job.id}`} color="primary" type="inherit">
                  {job.title}
                </Link>
              </Heading>
              <Badge {...JOB_STATUS[job.status]} />
            </HStack>
            <HStack gap={2} wrap="wrap">
              <Text color="secondary">{job.regionName ?? '-'}</Text>
              <Text color="secondary">{job.cropName ?? '-'}</Text>
              <Text color="secondary">{job.workTypeName ?? '-'}</Text>
              {job.workDetail != null && <Text color="secondary">{job.workDetail}</Text>}
            </HStack>
            <HStack gap={3} wrap="wrap" align="center">
              <Text size="lg" weight="bold" color="accent" hasTabularNumbers>
                일당 {formatWon(job.dailyWage ?? 0)}
              </Text>
              <Text color="secondary" hasTabularNumbers>
                남은 {job.remainingHeadcount ?? 0} / {job.headcount ?? 0}명
              </Text>
              <Text color="secondary" hasTabularNumbers>
                {workDaysOf(job)}
              </Text>
              {typeof job.distanceKm === 'number' && (
                <Text color="secondary">약 {job.distanceKm.toFixed(1)} km</Text>
              )}
            </HStack>
            <HStack gap={2} wrap="wrap" align="center">
              <Text color="secondary">구인자 {job.posterName ?? '-'}</Text>
              <Badge {...gradeBadge(job.posterGradeCode)} />
              {typeof job.posterAvgRating === 'number' && (
                <Text color="secondary">★{formatRating(job.posterAvgRating)}</Text>
              )}
            </HStack>
          </VStack>
        </HStack>
      }
    />
  );
}
