import { Grid, GridSpan } from '@astryxdesign/core/Grid';
import { HStack, VStack } from '@astryxdesign/core/Layout';
import { Link } from '@astryxdesign/core/Link';
import { Section } from '@astryxdesign/core/Section';
import { Text } from '@astryxdesign/core/Text';
import { VisuallyHidden } from '@astryxdesign/core/VisuallyHidden';
import { MediaTheme } from '@astryxdesign/core/theme';
import { useMediaQuery } from '@astryxdesign/core/hooks';
import { todayKst } from '../../lib/date';
import { LandingHeading } from './LandingHeading';
import {
  CROPS,
  barSpan,
  harvestCropsIn,
  joinNames,
  workIsActive,
  type Crop,
  type CropBar,
} from './cropCalendarData';

const MONTHS = [1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12] as const;

function MonthLabel({ children }: { children: string }) {
  return (
    <Text size="sm" weight="bold" justify="center" display="block" hasTabularNumbers>
      {children}
    </Text>
  );
}

function MonthHeader({ month, isMobile }: { month: number; isMobile: boolean }) {
  return (
    <Grid columns={14} gap={0.5} align="center">
      <GridSpan columns={2}>{null}</GridSpan>
      {MONTHS.map((item) => (
        <GridSpan key={item} columns={1}>
          {item === month ? (
            <Section variant="accent" padding={0} width="100%">
              <MediaTheme mode="dark">
                <MonthLabel>{isMobile ? String(item) : `${item}월`}</MonthLabel>
              </MediaTheme>
            </Section>
          ) : (
            <Text size="sm" color="secondary" justify="center" display="block" hasTabularNumbers>
              {isMobile ? item : `${item}월`}
            </Text>
          )}
        </GridSpan>
      ))}
    </Grid>
  );
}

type Segment = { columns: number; bar?: CropBar; key: string };

function segmentsOf(crop: Crop): readonly Segment[] {
  const segments: Segment[] = [];
  let cursor = 1;
  for (const bar of crop.bars) {
    if (bar.start > cursor) {
      segments.push({ columns: bar.start - cursor, key: `gap-${cursor}-${bar.start}` });
    }
    segments.push({
      columns: barSpan(bar),
      bar,
      key: `bar-${bar.work}-${bar.start}-${bar.end}`,
    });
    cursor = bar.end + 1;
  }
  if (cursor <= 12) {
    segments.push({ columns: 13 - cursor, key: `gap-${cursor}-13` });
  }
  return segments;
}

function BarLabel({ work, hasLabel }: { work: string; hasLabel: boolean }) {
  return (
    <Text size="sm" weight="semibold" display="block" justify="center">
      {hasLabel ? work : '\u00a0'}
    </Text>
  );
}

function CropRow({ crop, month }: { crop: Crop; month: number }) {
  return (
    <Grid columns={14} gap={0.5} align="center">
      <GridSpan columns={2}>
        <VStack gap={0}>
          <Link
            href={`/jobs?keyword=${encodeURIComponent(crop.name)}`}
            hasUnderline
            weight="semibold"
          >
            {crop.name}
          </Link>
          {crop.works.map((work) => (
            <VisuallyHidden key={`${work.work}-${work.start}-${work.end}`}>
              {`${work.work} ${work.start}월~${work.end}월`}
            </VisuallyHidden>
          ))}
        </VStack>
      </GridSpan>
      {segmentsOf(crop).map((segment) => {
        if (segment.bar === undefined) {
          return (
            <GridSpan key={segment.key} columns={segment.columns}>
              <VStack aria-hidden="true" width="100%" />
            </GridSpan>
          );
        }
        const active = workIsActive(crop, segment.bar.work, month);
        const hasLabel = segment.columns > 1;
        return (
          <GridSpan key={segment.key} columns={segment.columns}>
            <VStack aria-hidden="true" width="100%">
              <Section
                variant={active ? 'accent' : 'green'}
                data-bar="true"
                data-variant={active ? 'accent' : 'green'}
                padding={0}
                paddingBlock={1}
                width="100%"
              >
                {active ? (
                  <MediaTheme mode="dark">
                    <BarLabel work={segment.bar.work} hasLabel={hasLabel} />
                  </MediaTheme>
                ) : (
                  <BarLabel work={segment.bar.work} hasLabel={hasLabel} />
                )}
              </Section>
            </VStack>
          </GridSpan>
        );
      })}
    </Grid>
  );
}

export function CropCalendar() {
  const isMobile = useMediaQuery('(max-width: 820px)');
  const month = Number(todayKst().slice(5, 7));
  const crops = harvestCropsIn(month);
  const title = `${month}월은 ${joinNames(crops.map((crop) => crop.name))} 철`;

  return (
    <VStack
      as="section"
      aria-labelledby="landing-calendar-title"
      gap={4}
      paddingBlock={isMobile ? 6 : 8}
    >
      <VStack gap={2}>
        <LandingHeading id="landing-calendar-title">{title}</LandingHeading>
        <Text color="secondary">작물을 누르면 공고가 나와요.</Text>
      </VStack>
      <VStack gap={2}>
        <VStack aria-hidden="true">
          <MonthHeader month={month} isMobile={isMobile} />
        </VStack>
        {CROPS.map((crop) => (
          <CropRow key={crop.name} crop={crop} month={month} />
        ))}
      </VStack>
      <HStack>
        <Text size="sm" color="secondary">
          지역과 품종마다 시기가 달라요. (농촌진흥청 자료)
        </Text>
      </HStack>
    </VStack>
  );
}
