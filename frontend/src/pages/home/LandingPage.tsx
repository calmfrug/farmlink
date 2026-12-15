import { Center } from '@astryxdesign/core/Center';
import { Divider } from '@astryxdesign/core/Divider';
import { Grid, GridSpan } from '@astryxdesign/core/Grid';
import { useMediaQuery } from '@astryxdesign/core/hooks';
import { Link } from '@astryxdesign/core/Link';
import { HStack, VStack } from '@astryxdesign/core/Layout';
import { Section } from '@astryxdesign/core/Section';
import { StackItem } from '@astryxdesign/core/Stack';
import { Heading, Text } from '@astryxdesign/core/Text';
import { MediaTheme } from '@astryxdesign/core/theme';
import type { ReactNode } from 'react';
import type { Me } from '../../auth/AuthContext';
import { LinkButton } from '../../components/Button';
import { SiteFooter } from '../../components/SiteFooter';
import { SkeletonRows } from '../../components/Skeleton';
import { usePageTitle } from '../../lib/pageTitle';
import { LandingFrame } from './LandingFrame';
import {
  AppliedCard,
  CalendarCard,
  JobCard,
  PostCard,
  SettlementCard,
  Stage,
} from './LandingPreviews';
import { Reveal } from './LandingReveal';

const STEPS = [
  { n: '01', title: '지역, 작물, 날짜로 찾기', body: '남은 자리와 구인자 평점을 먼저 봐요.' },
  { n: '02', title: '지원하고 수락 기다리기', body: '수락되면 알림이 와요.' },
  { n: '03', title: '출근 알리고 정산 받기', body: '일한 날짜와 정산 금액을 확인해요.' },
] as const;
const NOTES = [
  { title: '출근 기록', body: '일한 날짜마다 구인자가 확인해요.' },
  { title: '정산 내역', body: '지급한 금액과 날짜가 남아요.' },
] as const;

function Gap({
  steps,
  isBothEnds = false,
  children,
}: {
  steps: number;
  isBothEnds?: boolean;
  children: ReactNode;
}) {
  if (steps === 0) {
    return children;
  }
  return (
    <VStack {...(isBothEnds ? { paddingBlock: 10 } : { paddingBlockStart: 10 })}>
      <Gap steps={steps - 1} isBothEnds={isBothEnds}>
        {children}
      </Gap>
    </VStack>
  );
}

function Column({ children }: { children: ReactNode }) {
  return (
    <VStack paddingInline={5}>
      <Center axis="horizontal">
        <VStack width="100%" maxWidth="72rem">
          {children}
        </VStack>
      </Center>
    </VStack>
  );
}

function Band({
  steps,
  tone,
  label,
  labelledBy,
  after,
  children,
}: {
  steps: number;
  tone?: 'green' | 'accent';
  label?: string;
  labelledBy?: string;
  after?: ReactNode;
  children: ReactNode;
}) {
  const column = <Column>{children}</Column>;
  return (
    <Gap steps={steps}>
      <VStack as="section" aria-label={label} aria-labelledby={labelledBy} width="100%">
        {tone === undefined ? (
          column
        ) : (
          <Section variant={tone} padding={0}>
            <Gap steps={steps} isBothEnds>
              {column}
            </Gap>
          </Section>
        )}
        {after}
      </VStack>
    </Gap>
  );
}

function displayType(isMobile: boolean, type: 'display-1' | 'display-2' | 'display-3') {
  return isMobile ? {} : { type };
}

function Eyebrow({ children }: { children: string }) {
  return (
    <Text size="base" weight="semibold" color="accent">
      {children}
    </Text>
  );
}

function Split({
  isMobile,
  isFlipped = false,
  isCopyWide = false,
  copy,
  stage,
}: {
  isMobile: boolean;
  isFlipped?: boolean;
  isCopyWide?: boolean;
  copy: ReactNode;
  stage: ReactNode;
}) {
  if (isMobile) {
    return (
      <Grid columns={1} gap={6}>
        {copy}
        {stage}
      </Grid>
    );
  }
  const copyColumn = <GridSpan columns={isCopyWide ? 3 : 2}>{copy}</GridSpan>;
  const stageColumn = <GridSpan columns={isCopyWide ? 2 : 3}>{stage}</GridSpan>;
  return (
    <Grid columns={5} gap={8} align="center">
      {isFlipped ? stageColumn : copyColumn}
      {isFlipped ? copyColumn : stageColumn}
    </Grid>
  );
}

export function LandingPage({ member, isLoading = false }: { member?: Me; isLoading?: boolean }) {
  usePageTitle('농업 일손 중개');
  return (
    <LandingFrame>
      {isLoading ? (
        <SkeletonRows />
      ) : (
        <LandingSections {...(member === undefined ? {} : { member })} />
      )}
    </LandingFrame>
  );
}

function LandingSections({ member }: { member?: Me }) {
  const isMobile = useMediaQuery('(max-width: 820px)');
  const start =
    member === undefined
      ? { to: '/signup', label: '가입하기' }
      : { to: member.memberType === 'ADMIN' ? '/admin' : '/my', label: '내 화면으로' };
  return (
    <VStack width="100%" paddingBlock={5}>
      <Band steps={isMobile ? 1 : 2} label="첫 화면">
        <Split
          isMobile={isMobile}
          isCopyWide
          copy={
            <VStack hAlign="start" gap={5}>
              <VStack hAlign="start" gap={3}>
                <Eyebrow>농업 일손 중개</Eyebrow>
                <Heading level={1} {...displayType(isMobile, 'display-1')} weight="bold">
                  일손이 필요한 농가와{' '}
                  <Text type="inherit" weight="bold" display="block">
                    일하고 싶은 사람을 잇다
                  </Text>
                </Heading>
              </VStack>
              <VStack>
                <Text type="large" color="secondary" display="block">
                  농가는 달력에서 작업일을 골라 공고를 올려요.
                </Text>
                <Text type="large" color="secondary" display="block">
                  작업자는 지역과 날짜로 공고를 찾아 지원해요.
                </Text>
              </VStack>
              <HStack gap={5} wrap="wrap" align="center">
                <LinkButton to="/jobs" size="lg">
                  공고 둘러보기
                </LinkButton>
                <Link href={start.to} hasUnderline weight="semibold">
                  {start.label}
                </Link>
              </HStack>
            </VStack>
          }
          stage={
            <Reveal>
              <Stage>
                <VStack gap={4}>
                  <JobCard />
                  <AppliedCard />
                </VStack>
              </Stage>
            </Reveal>
          }
        />
      </Band>

      <Band steps={isMobile ? 2 : 3} tone="green" labelledBy="landing-poster">
        <Split
          isMobile={isMobile}
          copy={
            <Reveal>
              <VStack gap={3} hAlign="start">
                <Eyebrow>일손 구하기</Eyebrow>
                <Heading
                  level={2}
                  {...displayType(isMobile, 'display-3')}
                  weight="bold"
                  id="landing-poster"
                >
                  공고는 바로 게시
                </Heading>
                <VStack>
                  <Text type="large" color="secondary" display="block" textWrap="pretty">
                    작업일, 일당, 인원을 적어요.
                  </Text>
                  <Text type="large" color="secondary" display="block" textWrap="pretty">
                    지원자의 평점과 노쇼 기록을 보고 수락해요.
                  </Text>
                </VStack>
                <Link href="/jobs/new" hasUnderline weight="semibold">
                  공고 등록하기
                </Link>
              </VStack>
            </Reveal>
          }
          stage={
            <Reveal>
              <VStack gap={2}>
                <Stage>
                  <Grid columns={isMobile ? 1 : 2} gap={4} align="center">
                    <CalendarCard />
                    <PostCard />
                  </Grid>
                </Stage>
                <Text size="xsm" color="secondary" display="block" justify="end">
                  화면 속 공고와 금액은 예시예요.
                </Text>
              </VStack>
            </Reveal>
          }
        />
      </Band>

      <Band steps={isMobile ? 2 : 3} labelledBy="landing-worker">
        <Split
          isMobile={isMobile}
          isFlipped
          copy={
            <Reveal>
              <VStack gap={3} hAlign="start">
                <Eyebrow>일 찾기</Eyebrow>
                <Heading
                  level={2}
                  {...displayType(isMobile, 'display-3')}
                  weight="bold"
                  id="landing-worker"
                >
                  가까운 농가 일을 골라 지원
                </Heading>
                <VStack width="100%">
                  <VStack as="ol" gap={0}>
                    {STEPS.map((step) => (
                      <VStack as="li" key={step.n}>
                        <Divider />
                        <HStack gap={4} paddingBlock={4}>
                          <Text weight="bold" color="accent" hasTabularNumbers>
                            {step.n}
                          </Text>
                          <VStack>
                            <Text weight="bold">{step.title}</Text>
                            <Text color="secondary">{step.body}</Text>
                          </VStack>
                        </HStack>
                      </VStack>
                    ))}
                  </VStack>
                  <Divider />
                </VStack>
                <Link href="/jobs" hasUnderline weight="semibold">
                  공고 둘러보기
                </Link>
              </VStack>
            </Reveal>
          }
          stage={
            <Reveal>
              <Stage>
                <Center axis="horizontal">
                  <VStack width="100%" maxWidth="26rem">
                    <SettlementCard />
                  </VStack>
                </Center>
              </Stage>
            </Reveal>
          }
        />
      </Band>

      <Band
        steps={isMobile ? 2 : 3}
        tone="accent"
        labelledBy="landing-closing"
        after={<ClosingNotes isMobile={isMobile} />}
      >
        <Reveal>
          <MediaTheme mode="dark">
            <VStack hAlign="center" gap={4}>
              <Heading
                level={2}
                {...displayType(isMobile, 'display-2')}
                weight="bold"
                id="landing-closing"
                justify="center"
              >
                일손을 구하거나 일을 찾는다
              </Heading>
              <Text type="large" display="block" justify="center">
                서로 상생하는 농촌 팜링크가 도와드려요.
              </Text>
              <LinkButton to={start.to} size="lg">
                {start.label}
              </LinkButton>
            </VStack>
          </MediaTheme>
        </Reveal>
      </Band>

      <Gap steps={2}>
        <Column>
          <SiteFooter hasLinks />
        </Column>
      </Gap>
    </VStack>
  );
}

function ClosingNotes({ isMobile }: { isMobile: boolean }) {
  return (
    <Gap steps={1}>
      <Column>
        <Reveal>
          <Center axis="horizontal">
            <VStack width="100%" maxWidth="44rem">
              <Divider />
              {isMobile ? (
                <VStack>
                  {NOTES.map((note, index) => (
                    <VStack key={note.title}>
                      {index > 0 && <Divider />}
                      <Note title={note.title} body={note.body} />
                    </VStack>
                  ))}
                </VStack>
              ) : (
                <HStack>
                  <StackItem size="fill">
                    <Note title={NOTES[0].title} body={NOTES[0].body} />
                  </StackItem>
                  <Divider orientation="vertical" />
                  <StackItem size="fill">
                    <Note title={NOTES[1].title} body={NOTES[1].body} paddingStart />
                  </StackItem>
                </HStack>
              )}
            </VStack>
          </Center>
        </Reveal>
      </Column>
    </Gap>
  );
}

function Note({
  title,
  body,
  paddingStart = false,
}: {
  title: string;
  body: string;
  paddingStart?: boolean;
}) {
  return (
    <VStack paddingBlock={5} {...(paddingStart ? { paddingInlineStart: 5 } : {})}>
      <Text weight="bold">{title}</Text>
      <Text color="secondary">{body}</Text>
    </VStack>
  );
}
