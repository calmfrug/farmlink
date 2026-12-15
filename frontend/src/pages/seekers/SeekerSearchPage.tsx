import type { UseQueryResult } from '@tanstack/react-query';
import { useState, type FormEvent } from 'react';
import { Center } from '@astryxdesign/core/Center';
import { Grid, GridSpan } from '@astryxdesign/core/Grid';
import { HStack, VStack } from '@astryxdesign/core/Layout';
import { Link } from '@astryxdesign/core/Link';
import { List, ListItem } from '@astryxdesign/core/List';
import { Heading, Text } from '@astryxdesign/core/Text';
import { useSearchParams } from 'react-router-dom';
import { useAuth } from '../../auth/useAuth';
import { useCodes, type CodeOption } from '../../api/hooks/useCodes';
import {
  useSeekerPostSearch,
  type SeekerPostSummary,
  type SeekerSearchResult,
} from '../../api/hooks/useSeekerPosts';
import { AreaError } from '../../components/AreaError';
import { Button, LinkButton } from '../../components/Button';
import { EmptyState } from '../../components/EmptyState';
import { FieldAction } from '../../components/Field';
import { Input } from '../../components/Input';
import { Page, PagePanel } from '../../components/Page';
import { PageHeader } from '../../components/PageHeader';
import { MultiChips } from '../../components/FilterChips';
import { Pagination } from '../../components/Pagination';
import { Select } from '../../components/Select';
import { ListBusy } from '../../components/ListBusy';
import { SkeletonRows } from '../../components/Skeleton';
import { SeekerStats } from '../../components/seeker/SeekerStats';
import { formatWon } from '../../lib/format';
import { LIMITS } from '../../lib/limits';
import {
  changeFilters,
  codesOf,
  parseListQuery,
  serverDateErrors,
  toApiRequest,
  type DateFieldErrors,
  type ListSchema,
} from '../../lib/listParams';
import { useForm } from '../../lib/useForm';
import { dateRangeRule, maxWageRule, type Rules } from '../../lib/validation';

const SEARCH_SCOPES = [
  { value: 'all', label: '전체' },
  { value: 'title', label: '제목' },
  { value: 'content', label: '소개' },
  { value: 'seeker', label: '작성자' },
] as const;

const SCOPED_TYPES = ['title', 'content', 'seeker'] as const;

type LoadedCodes = { regionCode: CodeOption[]; workTypeCode: CodeOption[] };
type CodeKey = keyof LoadedCodes;

function listSchema(codes: LoadedCodes): ListSchema {
  const anyOf = (options: CodeOption[]) =>
    ({ kind: 'anyOf', values: options.map((option) => option.code) }) as const;
  return {
    fields: {
      keyword: { kind: 'text', max: LIMITS.KEYWORD_MAX },
      searchType: { kind: 'oneOf', values: SCOPED_TYPES },
      regionCode: anyOf(codes.regionCode),
      workTypeCode: anyOf(codes.workTypeCode),
      dateFrom: { kind: 'date' },
      dateTo: { kind: 'date' },
      maxWage: { kind: 'nonNegativeInt' },
    },
    ranges: [['dateFrom', 'dateTo']],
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
  return { ...values, keyword, searchType: scoped ? values.searchType : '' };
}

function useLoadedCodes() {
  const region = useCodes('REGION');
  const workType = useCodes('WORK_TYPE');
  const failed = [region, workType].find((query) => query.isError);
  if (failed !== undefined) {
    return { status: 'error', error: failed.error, retry: () => void failed.refetch() } as const;
  }
  if (region.data === undefined || workType.data === undefined) {
    return { status: 'loading' } as const;
  }
  const codes: LoadedCodes = { regionCode: region.data, workTypeCode: workType.data };
  return { status: 'ready', codes } as const;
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
  codes: LoadedCodes;
  initial: FilterValues;
  selected: Readonly<Record<CodeKey, string[]>>;
  urlRangeError: string | null;
  serverErrors: DateFieldErrors;
  onSearch: (values: FilterValues) => void;
  onCodes: (key: CodeKey, next: string[]) => void;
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
            <FieldAction>
              <Button type="submit">검색</Button>
            </FieldAction>
          </Grid>
          <HStack gap={2} wrap="wrap" align="center">
            <MultiChips
              label="작업 종류"
              options={codes.workTypeCode}
              selected={selected.workTypeCode}
              onChange={(next) => onCodes('workTypeCode', next)}
            />
            <MultiChips
              label="지역"
              options={codes.regionCode}
              selected={selected.regionCode}
              onChange={(next) => onCodes('regionCode', next)}
            />
          </HStack>
          <Grid columns={{ minWidth: 192 }} gap={3} align="end">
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
          <Text color="secondary" size="sm">
            구직 글
          </Text>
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
  page,
  filtered,
  onPage,
}: {
  posts: UseQueryResult<SeekerSearchResult>;
  page: number;
  filtered: boolean;
  onPage: (page: number) => void;
}) {
  if (posts.isPending) {
    return <SkeletonRows rows={4} />;
  }
  if (posts.isError) {
    if (Object.keys(serverDateErrors(posts.error)).length > 0) {
      return null;
    }
    return <AreaError error={posts.error} onRetry={() => void posts.refetch()} />;
  }
  if (posts.data.totalElements === 0) {
    return (
      <EmptyState
        message={filtered ? '조건에 맞는 구직 글이 없어요.' : '아직 올라온 구직 글이 없어요.'}
      />
    );
  }
  return (
    <ListBusy busy={posts.isPlaceholderData}>
      <VStack gap={4}>
        <List hasDividers>
          {posts.data.content.map((post) => (
            <SeekerPostRow key={post.id} post={post} />
          ))}
        </List>
        <Center axis="horizontal">
          <Pagination page={page} totalPages={posts.data.totalPages} onChange={onPage} />
        </Center>
      </VStack>
    </ListBusy>
  );
}

function SeekerSearch({ codes }: { codes: LoadedCodes }) {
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

  function changePage(next: number): void {
    setSearch((current) => {
      const params = new URLSearchParams(current);
      params.set('page', String(next));
      return params;
    });
  }

  return (
    <VStack gap={6}>
      <FilterBar
        codes={codes}
        initial={applied}
        selected={selected}
        urlRangeError={request.kind === 'invalidRange' ? request.message : null}
        serverErrors={serverDateErrors(posts.error)}
        onSearch={(values) => setSearch(changeFilters(search, queryChangesOf(values)))}
        onCodes={(key, next) => setSearch(changeFilters(search, { [key]: next.join(',') }))}
      />
      {request.kind === 'ready' && (
        <SeekerResults
          posts={posts}
          page={query.page}
          filtered={Object.keys(query.values).length > 0}
          onPage={changePage}
        />
      )}
    </VStack>
  );
}

export function SeekerSearchPage() {
  const auth = useAuth();
  const codes = useLoadedCodes();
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
      {codes.status === 'loading' && <SkeletonRows />}
      {codes.status === 'error' && <AreaError error={codes.error} onRetry={codes.retry} />}
      {codes.status === 'ready' && <SeekerSearch codes={codes.codes} />}
    </Page>
  );
}
