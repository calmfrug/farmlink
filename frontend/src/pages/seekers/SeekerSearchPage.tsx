import { CheckboxInput } from '@astryxdesign/core/CheckboxInput';
import { VStack } from '@astryxdesign/core/Layout';
import { Text } from '@astryxdesign/core/Text';
import { useSearchParams } from 'react-router-dom';
import { uniqueById, type CursorListQuery } from '../../api/cursorQuery';
import { useCodeFilter, waitsForCodes } from '../../api/hooks/useCodes';
import { useMyOpenDates } from '../../api/hooks/useMyJobs';
import {
  useSeekerPostSearch,
  type SeekerPostSummary,
  type SeekerSearchPage as SeekerSearchPageData,
} from '../../api/hooks/useSeekerPosts';
import { useAuth } from '../../auth/useAuth';
import { AreaError } from '../../components/AreaError';
import { ButtonLink } from '../../components/ButtonLink';
import { EmptyState } from '../../components/EmptyState';
import { GradeToken } from '../../components/GradeToken';
import { ListBusy } from '../../components/ListBusy';
import { LoadMore } from '../../components/LoadMore';
import { Page } from '../../components/Page';
import { PageHeader } from '../../components/PageHeader';
import { QueryArea } from '../../components/QueryArea';
import { NoteLine, Row, RowList } from '../../components/RowList';
import { DesiredPay } from '../../components/seeker/DesiredPay';
import { SkeletonRows } from '../../components/Skeleton';
import { formatDayRange, formatMonthDays } from '../../lib/date';
import { LIMITS } from '../../lib/limits';
import {
  changeFilters,
  codeValuesOf,
  parseListQuery,
  serverDateErrors,
  toApiRequest,
  type ListSchema,
} from '../../lib/listParams';
import { useScrollRestore } from '../../lib/useScrollRestore';
import { personNotesOf } from '../my/personRow';
import { SeekerFilters } from './SeekerFilters';
import { CODE_KEYS, queryChangesOf, type CodeFilters, type CodeKey } from './seekerSearchFilters';

const SCOPED_TYPES = ['title', 'content', 'seeker'] as const;
const OPEN_DATES_KEY = 'openDates';

function listSchema(codes: CodeFilters): ListSchema<'/api/seeker-posts'> {
  const codesIn = (key: CodeKey) =>
    ({ kind: 'anyOf', values: codeValuesOf(codes[key].options) }) as const;
  return {
    fields: {
      keyword: { kind: 'text', max: LIMITS.KEYWORD_MAX },
      searchType: { kind: 'oneOf', values: SCOPED_TYPES },
      regionCode: codesIn('regionCode'),
      workTypeCode: codesIn('workTypeCode'),
      dateFrom: { kind: 'date' },
      dateTo: { kind: 'date' },
      maxWage: { kind: 'nonNegativeInt' },
      wageType: { kind: 'oneOf', values: ['HOURLY'] },
    },
    ranges: [['dateFrom', 'dateTo']],
    usesCursor: true,
  };
}

function useCodeFilters(): CodeFilters {
  return { regionCode: useCodeFilter('REGION'), workTypeCode: useCodeFilter('WORK_TYPE') };
}

function daysOf({
  firstAvailableDate,
  lastAvailableDate,
  availableDayCount,
}: SeekerPostSummary): string {
  const range = formatDayRange(firstAvailableDate, lastAvailableDate);
  return availableDayCount === 1 ? range : `${range} 중 ${availableDayCount}일`;
}

function SeekerPostRow({ post }: { post: SeekerPostSummary }) {
  const { seeker, matchedDates } = post;
  return (
    <Row
      title={post.title}
      to={`/seekers/${post.id}`}
      note={[post.regionName, post.workTypeName ?? '작업 무관', daysOf(post)]}
      detail={
        <NoteLine
          notes={[
            <strong key="name" className="seeker-name">
              {seeker.name} <GradeToken code={seeker.gradeCode} />
            </strong>,
            ...personNotesOf(seeker),
          ]}
        />
      }
      end={
        <>
          <DesiredPay post={post} />
          {matchedDates != null && matchedDates.length > 0 && (
            <p className="matched-dates">{formatMonthDays(matchedDates)} 가능</p>
          )}
        </>
      }
    />
  );
}

function SeekerResults({
  posts,
  filtered,
}: {
  posts: CursorListQuery<SeekerSearchPageData>;
  filtered: boolean;
}) {
  if (Object.keys(serverDateErrors(posts.error)).length > 0) {
    return null;
  }
  return (
    <QueryArea query={posts} rows={4}>
      {(data) => {
        const rows = uniqueById(data.pages.flatMap((page) => page.content));
        if (rows.length === 0 && !posts.hasNextPage) {
          return (
            <EmptyState
              message={filtered ? '조건에 맞는 구직 글이 없어요.' : '아직 올라온 구직 글이 없어요.'}
            />
          );
        }
        return (
          <ListBusy busy={posts.isPlaceholderData}>
            <VStack gap={4}>
              {rows.length > 0 && (
                <RowList label="구직 글">
                  {rows.map((post) => (
                    <SeekerPostRow key={post.id} post={post} />
                  ))}
                </RowList>
              )}
              {posts.hasNextPage && data.pages.at(-1)?.content.length === 0 && (
                <Text role="status" color="secondary">
                  여기까지는 맞는 구직 글이 없어요. [더 보기]를 누르면 이어서 찾아요.
                </Text>
              )}
              <LoadMore query={posts} loaded={`구직 글 ${rows.length}건을 불러왔어요.`} />
            </VStack>
          </ListBusy>
        );
      }}
    </QueryArea>
  );
}

function SeekerSearch({ codes, isUser }: { codes: CodeFilters; isUser: boolean }) {
  const [search, setSearch] = useSearchParams();
  const openDates = useMyOpenDates(isUser);
  const wantsOpenDates = isUser && search.get(OPEN_DATES_KEY) === 'true';
  const dates = openDates.data?.dates ?? [];
  const schema = listSchema(codes);
  const parsed = parseListQuery(search, schema).values;
  const values =
    parsed.maxWage === undefined
      ? Object.fromEntries(Object.entries(parsed).filter(([key]) => key !== 'wageType'))
      : { wageType: 'DAILY', ...parsed };
  const onlyOpenDates = wantsOpenDates && dates.length > 0;
  const request = toApiRequest(
    { page: 1, values: onlyOpenDates ? { ...values, availableOn: dates.join(',') } : values },
    schema,
  );
  const waitsForDates = wantsOpenDates && openDates.data === undefined;
  const posts = useSeekerPostSearch(
    request.kind === 'ready' ? Object.fromEntries(request.params) : {},
    request.kind === 'ready' && !waitsForDates,
  );
  useScrollRestore(posts.data !== undefined && !posts.isPlaceholderData);
  const change = (changes: Readonly<Record<string, string | null>>) =>
    setSearch((current) => changeFilters(current, changes));

  return (
    <VStack gap={5}>
      <SeekerFilters
        codes={codes}
        applied={values}
        urlRangeError={request.kind === 'invalidRange' ? request.message : null}
        serverErrors={serverDateErrors(posts.error)}
        onSearch={(form) => change(queryChangesOf(form))}
        onCodes={(key, next, form) =>
          change({ ...(form === null ? {} : queryChangesOf(form)), [key]: next.join(',') })
        }
        onRemoveChip={(chip) => change(chip.changes)}
        onReset={() => setSearch(new URLSearchParams())}
      />
      {dates.length > 0 && (
        <CheckboxInput
          className="open-dates"
          label="내 공고에 자리가 남은 날에 올 수 있는 사람만"
          description={`“${openDates.data?.jobTitle ?? ''}” 공고에서 ${formatMonthDays(dates)}에 자리가 남았어요.`}
          value={wantsOpenDates}
          onChange={(checked) => change({ [OPEN_DATES_KEY]: checked ? 'true' : null })}
        />
      )}
      {waitsForDates && openDates.isError && (
        <AreaError error={openDates.error} onRetry={() => void openDates.refetch()} />
      )}
      {request.kind === 'ready' && !(waitsForDates && openDates.isError) && (
        <SeekerResults posts={posts} filtered={onlyOpenDates || Object.keys(values).length > 0} />
      )}
    </VStack>
  );
}

export function SeekerSearchPage() {
  const auth = useAuth();
  const codes = useCodeFilters();
  const [search] = useSearchParams();
  const isLoading = waitsForCodes(codes, CODE_KEYS, search);
  const isUser = auth.status === 'member' && auth.me.memberType === 'USER';
  return (
    <Page>
      <PageHeader
        title="작업자 찾기"
        action={
          isUser ? (
            <ButtonLink to="/seekers/new" variant="secondary">
              구직 글 쓰기
            </ButtonLink>
          ) : undefined
        }
      />
      {isLoading ? <SkeletonRows /> : <SeekerSearch codes={codes} isUser={isUser} />}
    </Page>
  );
}
