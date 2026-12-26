import { useState, type FormEvent } from 'react';
import { Grid, GridSpan } from '@astryxdesign/core/Grid';
import { HStack, VStack } from '@astryxdesign/core/Layout';
import { Link } from '@astryxdesign/core/Link';
import { List, ListItem } from '@astryxdesign/core/List';
import { Heading, Text } from '@astryxdesign/core/Text';
import { useSearchParams } from 'react-router-dom';
import { useAuth } from '../../auth/useAuth';
import { useCodeFilter, waitsForCodes, type CodeFilter } from '../../api/hooks/useCodes';
import { uniqueById, type CursorListQuery } from '../../api/cursorQuery';
import {
  useSeekerPostSearch,
  type SeekerPostSummary,
  type SeekerSearchPage as SeekerSearchPageData,
} from '../../api/hooks/useSeekerPosts';
import { CodeFilterError } from '../../components/CodeFilter';
import { QueryArea } from '../../components/QueryArea';
import { Button, LinkButton } from '../../components/Button';
import { EmptyState } from '../../components/EmptyState';
import { Input } from '../../components/Input';
import { Page, PagePanel } from '../../components/Page';
import { PageHeader } from '../../components/PageHeader';
import { MultiChips } from '../../components/FilterChips';
import { Select } from '../../components/Select';
import { ListBusy } from '../../components/ListBusy';
import { LoadMore } from '../../components/LoadMore';
import { SkeletonRows } from '../../components/Skeleton';
import { SeekerStats } from '../../components/seeker/SeekerStats';
import { formatWon } from '../../lib/format';
import { LIMITS } from '../../lib/limits';
import {
  changeFilters,
  codesOf,
  codeValuesOf,
  parseListQuery,
  serverDateErrors,
  toApiRequest,
  type DateFieldErrors,
  type ListSchema,
} from '../../lib/listParams';
import { useForm } from '../../lib/useForm';
import {
  dateRangeRule,
  maxWageRule,
  validate,
  withoutSeparators,
  type Rules,
} from '../../lib/validation';
import { useScrollRestore } from '../../lib/useScrollRestore';

const SEARCH_SCOPES = [
  { value: 'all', label: '전체' },
  { value: 'title', label: '제목' },
  { value: 'content', label: '소개' },
  { value: 'seeker', label: '작성자' },
] as const;

const SCOPED_TYPES = ['title', 'content', 'seeker'] as const;

type CodeKey = 'workTypeCode' | 'regionCode';
type CodeFilters = Record<CodeKey, CodeFilter>;

const CODE_LABELS: Readonly<Record<CodeKey, string>> = {
  workTypeCode: '작업 종류',
  regionCode: '지역',
};
const CODE_KEYS: readonly CodeKey[] = ['workTypeCode', 'regionCode'];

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
    },
    ranges: [['dateFrom', 'dateTo']],
    usesCursor: true,
  };
}

type FilterValues = {
  keyword: string;
  searchType: string;
  dateFrom: string;
  dateTo: string;
  maxWage: string;
};

const FILTER_RULES: Rules<FilterValues> = { maxWage: [maxWageRule] };

function queryChangesOf(values: FilterValues): Record<string, string> {
  const keyword = values.keyword.trim();
  const scoped = keyword !== '' && values.searchType !== 'all';
  return {
    ...values,
    keyword,
    searchType: scoped ? values.searchType : '',
    maxWage: withoutSeparators(values.maxWage),
  };
}

function useCodeFilters(): CodeFilters {
  return { regionCode: useCodeFilter('REGION'), workTypeCode: useCodeFilter('WORK_TYPE') };
}

function FilterBar({
  codes,
  initial,
  selected,
  urlRangeError,
  serverErrors,
  onSearch,
  onCodes,
}: {
  codes: CodeFilters;
  initial: FilterValues;
  selected: Readonly<Record<CodeKey, string[]>>;
  urlRangeError: string | null;
  serverErrors: DateFieldErrors;
  onSearch: (values: FilterValues) => void;
  onCodes: (key: CodeKey, next: string[], values: FilterValues | null) => void;
}) {
  const form = useForm(initial, FILTER_RULES);
  const [rangeError, setRangeError] = useState(urlRangeError);
  const initialKey = JSON.stringify(initial);
  const [seenKey, setSeenKey] = useState(initialKey);
  if (seenKey !== initialKey) {
    setSeenKey(initialKey);
    form.reset();
    setRangeError(urlRangeError);
  }

  function changeDate(key: 'dateFrom' | 'dateTo', value: string): void {
    form.change(key, value);
    setRangeError(null);
  }

  function submit(event: FormEvent<HTMLFormElement>): void {
    event.preventDefault();
    if (!form.validateForSubmit(event.currentTarget)) {
      return;
    }
    const message = dateRangeRule(form.values.dateFrom, form.values.dateTo);
    setRangeError(message);
    if (message === null) {
      onSearch(form.values);
    }
  }

  function changeCodes(key: CodeKey, next: string[]): void {
    const message = dateRangeRule(form.values.dateFrom, form.values.dateTo);
    setRangeError(message);
    form.blur('maxWage');
    const valid = message === null && Object.keys(validate(form.values, FILTER_RULES)).length === 0;
    onCodes(key, next, valid ? form.values : null);
  }

  return (
    <PagePanel label="검색 조건">
      <form noValidate onSubmit={submit}>
        <VStack gap={3}>
          <Grid columns={{ minWidth: 160 }} gap={3} align="end">
            <Select
              label="검색 범위"
              name="searchType"
              size="medium"
              value={form.values.searchType}
              onChange={(event) => form.change('searchType', event.target.value)}
            >
              {SEARCH_SCOPES.map((scope) => (
                <option key={scope.value} value={scope.value}>
                  {scope.label}
                </option>
              ))}
            </Select>
            <GridSpan columns={2}>
              <Input
                label="검색어"
                name="keyword"
                type="search"
                size="medium"
                maxLength={LIMITS.KEYWORD_MAX}
                value={form.values.keyword}
                onChange={(event) => form.change('keyword', event.target.value)}
              />
            </GridSpan>
            <HStack>
              <Button type="submit">검색</Button>
            </HStack>
          </Grid>
          <HStack gap={2} wrap="wrap" align="center">
            {CODE_KEYS.map((key) => (
              <MultiChips
                key={key}
                label={CODE_LABELS[key]}
                options={codes[key].options}
                selected={selected[key]}
                onChange={(next) => changeCodes(key, next)}
              />
            ))}
          </HStack>
          <CodeFilterError
            filters={CODE_KEYS.map((key) => ({
              label: CODE_LABELS[key],
              filter: codes[key],
              appliedCount: selected[key].length,
              onClear: () => changeCodes(key, []),
            }))}
          />
          <Grid columns={{ minWidth: 192 }} gap={3} align="start">
            <Input
              label="날짜 시작"
              name="dateFrom"
              type="date"
              size="medium"
              value={form.values.dateFrom}
              onChange={(event) => changeDate('dateFrom', event.target.value)}
              error={serverErrors.dateFrom}
            />
            <Input
              label="날짜 종료"
              name="dateTo"
              type="date"
              size="medium"
              value={form.values.dateTo}
              onChange={(event) => changeDate('dateTo', event.target.value)}
              error={rangeError ?? serverErrors.dateTo}
            />
            <Input
              label="희망 일당"
              name="maxWage"
              inputMode="numeric"
              size="medium"
              suffix="원 이하"
              value={form.values.maxWage}
              onChange={(event) => form.change('maxWage', event.target.value)}
              onBlur={() => form.blur('maxWage')}
              error={form.errors.maxWage}
            />
          </Grid>
        </VStack>
      </form>
    </PagePanel>
  );
}

function SeekerPostRow({ post }: { post: SeekerPostSummary }) {
  return (
    <ListItem
      label={
        <VStack gap={2}>
          <Heading level={3}>
            <Link href={`/seekers/${post.id}`} color="primary" type="inherit">
              {post.title}
            </Link>
          </Heading>
          <Text color="secondary">{`${post.regionName} · ${post.workTypeName ?? '작업 무관'}`}</Text>
          <HStack gap={3} align="center" wrap="wrap">
            <Text
              size="lg"
              weight="bold"
              color="accent"
              hasTabularNumbers
            >{`희망 ${formatWon(post.desiredWage)}`}</Text>
            <Text color="secondary" hasTabularNumbers>
              {`${post.firstAvailableDate} ~ ${post.lastAvailableDate} (${post.availableDayCount}일)`}
            </Text>
          </HStack>
          <SeekerStats seeker={post.seeker} />
        </VStack>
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
                <List hasDividers>
                  {rows.map((post) => (
                    <SeekerPostRow key={post.id} post={post} />
                  ))}
                </List>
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

function SeekerSearch({ codes }: { codes: CodeFilters }) {
  const [search, setSearch] = useSearchParams();
  const schema = listSchema(codes);
  const query = parseListQuery(search, schema);
  const request = toApiRequest(query, schema);
  const applied: FilterValues = {
    keyword: query.values.keyword ?? '',
    searchType: query.values.searchType ?? 'all',
    dateFrom: query.values.dateFrom ?? '',
    dateTo: query.values.dateTo ?? '',
    maxWage: query.values.maxWage ?? '',
  };
  const selected: Record<CodeKey, string[]> = {
    regionCode: codesOf(query.values.regionCode),
    workTypeCode: codesOf(query.values.workTypeCode),
  };
  const posts = useSeekerPostSearch(
    request.kind === 'ready' ? Object.fromEntries(request.params) : {},
    request.kind === 'ready',
  );
  useScrollRestore(posts.data !== undefined && !posts.isPlaceholderData);

  return (
    <VStack gap={6}>
      <FilterBar
        codes={codes}
        initial={applied}
        selected={selected}
        urlRangeError={request.kind === 'invalidRange' ? request.message : null}
        serverErrors={serverDateErrors(posts.error)}
        onSearch={(values) => setSearch(changeFilters(search, queryChangesOf(values)))}
        onCodes={(key, next, values) =>
          setSearch(
            changeFilters(search, {
              ...(values === null ? {} : queryChangesOf(values)),
              [key]: next.join(','),
            }),
          )
        }
      />
      {request.kind === 'ready' && (
        <SeekerResults posts={posts} filtered={Object.keys(query.values).length > 0} />
      )}
    </VStack>
  );
}

export function SeekerSearchPage() {
  const auth = useAuth();
  const codes = useCodeFilters();
  const [search] = useSearchParams();
  const isLoading = waitsForCodes(codes, CODE_KEYS, search);
  return (
    <Page>
      <PageHeader
        title="구직 글 목록"
        action={
          auth.status === 'member' && auth.me.memberType === 'USER' ? (
            <LinkButton to="/seekers/new">구직 글 쓰기</LinkButton>
          ) : undefined
        }
      />
      {isLoading ? <SkeletonRows /> : <SeekerSearch codes={codes} />}
    </Page>
  );
}
