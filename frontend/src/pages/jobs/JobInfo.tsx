import { Grid } from '@astryxdesign/core/Grid';
import { HStack, VStack } from '@astryxdesign/core/Layout';
import { MetadataList, MetadataListItem } from '@astryxdesign/core/MetadataList';
import { Text } from '@astryxdesign/core/Text';
import { Thumbnail } from '@astryxdesign/core/Thumbnail';
import { AspectRatio } from '@astryxdesign/core/AspectRatio';
import { useMediaQuery } from '@astryxdesign/core/hooks';
import { useState, type ReactNode } from 'react';
import type { JobDetail } from '../../api/hooks/useJobs';
import { Badge, BlindedBadge } from '../../components/Badge';
import { GradeToken } from '../../components/GradeToken';
import { Button, LinkButton } from '../../components/Button';
import { KakaoMap } from '../../components/map/KakaoMap';
import { PagePanel } from '../../components/Page';
import { PageHeader } from '../../components/PageHeader';
import { formatRating, formatWon } from '../../lib/format';
import { JOB_STATUS } from '../../lib/labels';
import { JobWeather } from './JobWeather';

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

export function JobPhotos({ job }: { job: JobDetail }) {
  const files = job.files ?? [];
  const [picked, setPicked] = useState(0);
  const current = files[Math.min(picked, files.length - 1)];
  if (current === undefined) {
    return null;
  }
  const number = files.indexOf(current) + 1;
  return (
    <PagePanel label="사진">
      <AspectRatio ratio={16 / 9} fit="cover">
        <img src={`/api/files/${current.id}`} alt={`${job.title ?? ''} 사진 ${number}`} />
      </AspectRatio>
      {files.length > 1 && (
        <HStack gap={2} wrap="wrap">
          {files.map((file, index) => (
            <Thumbnail
              key={file.id ?? index}
              src={`/api/files/${file.id}/thumbnail`}
              label={`사진 ${index + 1} 크게 보기`}
              onClick={() => setPicked(index)}
            />
          ))}
        </HStack>
      )}
    </PagePanel>
  );
}

export function JobInfo({
  job,
  aside,
  addressNote,
  isWorkFirst = false,
  children,
}: {
  job: JobDetail;
  aside?: ReactNode;
  addressNote?: string;
  isWorkFirst?: boolean;
  children?: ReactNode;
}) {
  const narrow = useMediaQuery('(max-width: 820px)');
  const content = (
    <>
      <Panel label="공고 내용">
        <Facts
          rows={[
            ['지역', job.regionName ?? '-'],
            ['품목', job.cropName ?? '-'],
            ['작업 종류', job.workTypeName ?? '-'],
            ...(job.workDetail == null ? [] : [['세부 작업', job.workDetail] as const]),
            [
              '주소',
              <VStack key="address" gap={1}>
                <Text>{job.address ?? '-'}</Text>
                {addressNote !== undefined && <Text color="secondary">{addressNote}</Text>}
              </VStack>,
            ],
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
    </>
  );
  const work = (
    <>
      <PagePanel label="근무 조건" isAccent>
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
              <Text key="wage" weight="bold" color="accent" hasTabularNumbers>
                {formatWon(job.dailyWage ?? 0)}
              </Text>,
            ],
            [
              '시작 시간',
              <Text key="time" hasTabularNumbers>
                {job.startTime ?? '-'}
              </Text>,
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
      </PagePanel>
      <JobWeather weather={job.weather} />
      {aside}
    </>
  );
  if (narrow) {
    return (
      <VStack gap={6}>
        {isWorkFirst ? work : content}
        {isWorkFirst ? content : work}
      </VStack>
    );
  }
  return (
    <Grid columns={{ minWidth: 400 }} gap={6} align="start">
      <VStack gap={6}>{content}</VStack>
      <VStack gap={6}>{work}</VStack>
    </Grid>
  );
}

export function PosterRow({
  job,
  showActions,
  onReport,
}: {
  job: JobDetail;
  showActions: boolean;
  onReport?: () => void;
}) {
  const { poster } = job;
  return (
    <PagePanel label="구인자">
      <HStack gap={3} align="center" wrap="wrap">
        <Text color="secondary">구인자</Text>
        <Text weight="semibold">{poster.name ?? '-'}</Text>
        <GradeToken code={poster.gradeCode} />
        <Text>평점 ★{formatRating(poster.avgRating)}</Text>
        <Text>완료 {poster.completedCount ?? 0}건</Text>
        {showActions && (
          <HStack gap={2} align="center">
            <LinkButton to={`/members/${poster.id}`} variant="secondary" size="sm">
              프로필
            </LinkButton>
            <Button variant="secondary" size="sm" onClick={onReport}>
              신고하기
            </Button>
          </HStack>
        )}
      </HStack>
    </PagePanel>
  );
}
