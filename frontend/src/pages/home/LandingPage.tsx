import { Center } from '@astryxdesign/core/Center';
import { Divider } from '@astryxdesign/core/Divider';
import { Grid } from '@astryxdesign/core/Grid';
import { useMediaQuery } from '@astryxdesign/core/hooks';
import { HStack, VStack } from '@astryxdesign/core/Layout';
import { TableRow } from '@astryxdesign/core/Table';
import { Heading, Text } from '@astryxdesign/core/Text';
import { LinkButton } from '../../components/Button';
import { SiteFooter } from '../../components/SiteFooter';
import { Table, Td } from '../../components/Table';
import { usePageTitle } from '../../lib/pageTitle';
import { CropCalendar } from './CropCalendar';
import { LandingFrame } from './LandingFrame';
import { LandingHeading } from './LandingHeading';
import { LandingJobs } from './LandingJobs';
import { LandingSearch } from './LandingSearch';

function WorkRecordExample() {
  return (
    <VStack gap={2}>
      <VStack aria-hidden="true">
        <Table columns={['날짜', '출근', { label: '일당', align: 'end' }]}>
          <TableRow>
            <Td>12/19 (토)</Td>
            <Td>확인</Td>
            <Td align="end">120,000원</Td>
          </TableRow>
          <TableRow>
            <Td>12/20 (일)</Td>
            <Td>확인</Td>
            <Td align="end">120,000원</Td>
          </TableRow>
          <TableRow>
            <Td>12/21 (월)</Td>
            <Td>확인</Td>
            <Td align="end">120,000원</Td>
          </TableRow>
          <TableRow>
            <Td colSpan={2}>
              <Text weight="bold">정산</Text>
            </Td>
            <Td align="end">
              <Text weight="bold">360,000원</Text>
            </Td>
          </TableRow>
        </Table>
      </VStack>
      <Text size="sm" color="secondary">
        표의 날짜와 금액은 예시예요.
      </Text>
    </VStack>
  );
}

function WorkRecord({ isMobile }: { isMobile: boolean }) {
  return (
    <VStack
      as="section"
      aria-labelledby="landing-work-title"
      gap={4}
      paddingBlock={isMobile ? 6 : 8}
    >
      <Grid columns={isMobile ? 1 : 2} gap={6} align="center">
        <VStack gap={3}>
          <LandingHeading id="landing-work-title">
            일한 날과 받을 돈을 한 표에서 봐요
          </LandingHeading>
          <Text color="secondary">출근한 날의 일당을 더해 정산해요.</Text>
        </VStack>
        <WorkRecordExample />
      </Grid>
    </VStack>
  );
}

function PosterGuide({ isMobile }: { isMobile: boolean }) {
  return (
    <VStack
      as="section"
      aria-labelledby="landing-poster-title"
      gap={5}
      paddingBlock={isMobile ? 6 : 8}
    >
      <Divider />
      <HStack justify="between" align="center" gap={4} wrap="wrap">
        <VStack gap={2}>
          <LandingHeading id="landing-poster-title">일손이 필요한 농가라면</LandingHeading>
          <Text color="secondary">작업일, 일당, 인원을 적으면 공고가 바로 올라가요.</Text>
        </VStack>
        <LinkButton to="/jobs/new" variant="secondary" size="lg">
          공고 등록하기
        </LinkButton>
      </HStack>
    </VStack>
  );
}

export function LandingPage() {
  usePageTitle('농업 일손 중개');
  const isMobile = useMediaQuery('(max-width: 820px)');
  return (
    <LandingFrame>
      <VStack paddingInline={5}>
        <Center axis="horizontal">
          <VStack width="100%" maxWidth="72rem">
            <VStack
              as="section"
              aria-labelledby="landing-search-title"
              gap={5}
              paddingBlock={isMobile ? 6 : 8}
            >
              <VStack gap={2}>
                <Heading
                  level={1}
                  id="landing-search-title"
                  type={isMobile ? 'display-3' : 'display-1'}
                  weight="bold"
                  textWrap="balance"
                >
                  언제, 어디서 일할까요?
                </Heading>
                <Text type="large" color="secondary">
                  농가의 일자리를 지역과 날짜로 찾아요.
                </Text>
              </VStack>
              <LandingSearch />
            </VStack>
            <LandingJobs />
            <CropCalendar />
            <WorkRecord isMobile={isMobile} />
            <PosterGuide isMobile={isMobile} />
            <SiteFooter hasLinks />
          </VStack>
        </Center>
      </VStack>
    </LandingFrame>
  );
}
