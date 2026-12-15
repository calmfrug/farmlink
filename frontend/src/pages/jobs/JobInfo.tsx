import { Grid } from '@astryxdesign/core/Grid';
import { HStack, VStack } from '@astryxdesign/core/Layout';
import { MetadataList, MetadataListItem } from '@astryxdesign/core/MetadataList';
import { Text } from '@astryxdesign/core/Text';
import { Thumbnail } from '@astryxdesign/core/Thumbnail';
import { useState, type ReactNode } from 'react';
import type { JobDetail } from '../../api/hooks/useJobs';
import { Badge, BlindedBadge } from '../../components/Badge';
import { Button, LinkButton } from '../../components/Button';
import { KakaoMap } from '../../components/map/KakaoMap';
import { PagePanel } from '../../components/Page';
import { PageHeader } from '../../components/PageHeader';
import { ReportModal } from '../../components/ReportModal';
import { formatRating, formatWon } from '../../lib/format';
import { JOB_STATUS, gradeBadge } from '../../lib/labels';

export function Panel({ label, children }: { label: string; children: ReactNode }) {
  return <PagePanel label={label}>{children}</PagePanel>;
}

export function Lines({ text }: { text: string }) {
  return (
    <VStack gap={1}>
      {text.split('\n').map((line, index) => (
        <Text key={index} as="p">
          {line}
        </Text>
      ))}
    </VStack>
  );
}

export function Facts({ rows }: { rows: readonly (readonly [label: string, value: ReactNode])[] }) {
  return (
    <MetadataList label={{ width: 96 }}>
      {rows.map(([label, value]) => (
        <MetadataListItem key={label} label={label}>
          {value}
        </MetadataListItem>
      ))}
    </MetadataList>
  );
}

export function JobHeading({
  job,
  action,
  note,
}: {
  job: JobDetail;
  action?: ReactNode;
  note?: ReactNode;
}) {
  return (
    <PageHeader
      title={job.title ?? ''}
      badge={
        <HStack gap={3} align="center" wrap="wrap">
          <Badge {...JOB_STATUS[job.status]} />
          <BlindedBadge post={job} />
          {note}
        </HStack>
      }
      action={action}
    />
  );
}

export function JobInfo({
  job,
  aside,
  children,
}: {
  job: JobDetail;
  aside?: ReactNode;
  children?: ReactNode;
}) {
  const files = job.files ?? [];
  return (
    <Grid columns={{ minWidth: 400 }} gap={6} align="start">
      <VStack gap={6}>
        <Panel label="공고 내용">
          {files.length > 0 && (
            <HStack gap={2} wrap="wrap" role="list">
              {files.map((file, index) => (
                <HStack key={file.id ?? index} role="listitem">
                  <Thumbnail src={`/api/files/${file.id}`} alt={file.originalName ?? '공고 사진'} />
                </HStack>
              ))}
            </HStack>
          )}
          <Facts
            rows={[
              ['지역', job.regionName ?? '-'],
              ['작물', job.cropName ?? '-'],
              ['작업 종류', job.workTypeName ?? '-'],
              ['주소', job.address ?? '-'],
              ['설명', <Lines key="description" text={job.description ?? '-'} />],
            ]}
          />
        </Panel>
        {job.latitude != null && job.longitude != null && (
          <PagePanel title="작업 장소 위치">
            <KakaoMap
              center={{ lat: job.latitude, lng: job.longitude }}
              level={4}
              marker={{ lat: job.latitude, lng: job.longitude }}
              readOnly
            />
          </PagePanel>
        )}
      </VStack>
      <VStack gap={6}>
        <Panel label="근무 조건">
          <Facts
            rows={[
              [
                '남은 인원',
                <Text
                  key="headcount"
                  hasTabularNumbers
                >{`${job.remainingHeadcount ?? 0} / ${job.headcount ?? 0}명`}</Text>,
              ],
              [
                '일당',
                <Text key="wage" weight="bold" hasTabularNumbers>
                  {formatWon(job.dailyWage ?? 0)}
                </Text>,
              ],
              [
                '근무 시간',
                <Text
                  key="time"
                  hasTabularNumbers
                >{`${job.startTime ?? '-'} ~ ${job.endTime ?? '-'}`}</Text>,
              ],
              [
                '작업일',
                <Text key="dates" hasTabularNumbers>
                  {(job.workDates ?? []).join(', ')}
                </Text>,
              ],
            ]}
          />
          {children}
        </Panel>
        {aside}
      </VStack>
    </Grid>
  );
}

export function PosterRow({ job, showActions }: { job: JobDetail; showActions: boolean }) {
  const { poster } = job;
  const [reporting, setReporting] = useState(false);
  return (
    <PagePanel label="구인자">
      <HStack gap={3} align="center" wrap="wrap">
        <Text color="secondary">구인자</Text>
        <Text weight="semibold">{poster.name ?? '-'}</Text>
        <Badge {...gradeBadge(poster.gradeCode)} />
        <Text>평점 ★{formatRating(poster.avgRating)}</Text>
        <Text>완료 {poster.completedCount ?? 0}건</Text>
        {showActions && (
          <HStack gap={2} align="center">
            <LinkButton to={`/members/${poster.id}`} variant="secondary" size="sm">
              프로필
            </LinkButton>
            <Button variant="secondary" size="sm" onClick={() => setReporting(true)}>
              신고하기
            </Button>
          </HStack>
        )}
      </HStack>
      {reporting && (
        <ReportModal targetId={poster.id} jobPostId={job.id} onClose={() => setReporting(false)} />
      )}
    </PagePanel>
  );
}
