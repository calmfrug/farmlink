import { useState, type FormEvent } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import { useAuth } from '../../auth/useAuth';
import { useCodes, type CodeOption } from '../../api/hooks/useCodes';
import {
  useSeekerPostSearch,
  type SeekerPostSummary,
  type SeekerSearchParams,
} from '../../api/hooks/useSeekerPosts';
import { AreaError } from '../../components/AreaError';
import { Button, LinkButton } from '../../components/Button';
import { EmptyState } from '../../components/EmptyState';
import { Input } from '../../components/Input';
import { PageHeader } from '../../components/PageHeader';
import { Pagination } from '../../components/Pagination';
import { SELECT, Select } from '../../components/Select';
import { SkeletonRows } from '../../components/Skeleton';
import { SeekerStats } from '../../components/seeker/SeekerStats';
import { CARD, CARD_BASE, PAGE, TRANSITION } from '../../components/styles';
import { formatWon } from '../../lib/format';
import { LIMITS } from '../../lib/limits';
import { changeFilters, parseListQuery, toApiRequest, type ListSchema } from '../../lib/listParams';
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

function listSchema(codes: LoadedCodes): ListSchema {
  const oneOf = (options: CodeOption[]) =>
    ({ kind: 'oneOf', values: options.map((option) => option.code) }) as const;
  return {
    fields: {
      keyword: { kind: 'text', max: LIMITS.KEYWORD_MAX },
      searchType: { kind: 'oneOf', values: SCOPED_TYPES },
      regionCode: oneOf(codes.regionCode),
      workTypeCode: oneOf(codes.workTypeCode),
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
  regionCode: string;
  workTypeCode: string;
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

function CodeFilter({
  options,
  label,
  name,
  value,
  onChange,
}: {
  options: CodeOption[];
  label: string;
  name: keyof FilterValues;
  value: string;
  onChange: (value: string) => void;
}) {
  return (
    <Select
      label={label}
      name={name}
      size="medium"
      value={value}
      onChange={(event) => onChange(event.target.value)}
    >
      <option value="">전체</option>
      {options.map((option) => (
        <option key={option.code} value={option.code}>
          {option.codeName}
        </option>
      ))}
    </Select>
  );
}

function FilterBar({
  codes,
  initial,
  urlRangeError,
  onSearch,
}: {
  codes: LoadedCodes;
  initial: FilterValues;
  urlRangeError: string | null;
  onSearch: (values: FilterValues) => void;
}) {
  const form = useForm(initial, FILTER_RULES);
  const [rangeError, setRangeError] = useState(urlRangeError);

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
    <div className={`${CARD} sticky top-20 z-20`}>
      <form noValidate onSubmit={submit} className="flex w-full flex-col gap-3">
        <div className="flex flex-wrap items-end gap-2">
          <select
            aria-label="검색 범위"
            name="searchType"
            className={`${SELECT} w-32`}
            value={form.values.searchType}
            onChange={(event) => form.change('searchType', event.target.value)}
          >
            {SEARCH_SCOPES.map((scope) => (
              <option key={scope.value} value={scope.value}>
                {scope.label}
              </option>
            ))}
          </select>
          <Input
            label="검색어"
            name="keyword"
            type="search"
            maxLength={LIMITS.KEYWORD_MAX}
            className="min-w-48 flex-1"
            value={form.values.keyword}
            onChange={(event) => form.change('keyword', event.target.value)}
          />
        </div>
        <div className="grid grid-cols-2 items-start gap-3 md:grid-cols-5">
          <CodeFilter
            options={codes.regionCode}
            label="지역"
            name="regionCode"
            value={form.values.regionCode}
            onChange={(value) => form.change('regionCode', value)}
          />
          <CodeFilter
            options={codes.workTypeCode}
            label="작업 종류"
            name="workTypeCode"
            value={form.values.workTypeCode}
            onChange={(value) => form.change('workTypeCode', value)}
          />
          <Input
            label="날짜 시작"
            name="dateFrom"
            type="date"
            size="medium"
            value={form.values.dateFrom}
            onChange={(event) => changeDate('dateFrom', event.target.value)}
          />
          <Input
            label="날짜 종료"
            name="dateTo"
            type="date"
            size="medium"
            value={form.values.dateTo}
            onChange={(event) => changeDate('dateTo', event.target.value)}
            error={rangeError ?? undefined}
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
        </div>
        <Button type="submit" className="self-end">
          검색
        </Button>
      </form>
    </div>
  );
}

function SeekerPostCard({ post }: { post: SeekerPostSummary }) {
  return (
    <li className={`${CARD_BASE} relative gap-1.5 hover:bg-bg-neutral-weak ${TRANSITION}`}>
      <div className="flex items-baseline justify-between gap-3">
        <h2 className="text-lg font-semibold text-fg-neutral">
          <Link
            to={`/seekers/${post.id}`}
            className="rounded-xl after:absolute after:inset-0 focus-visible:ring-2 focus-visible:ring-accent"
          >
            {post.title}
          </Link>
        </h2>
        <p className="shrink-0 text-lg font-semibold tabular-nums text-fg-neutral">
          {`희망 ${formatWon(post.desiredWage)}`}
        </p>
      </div>
      <p className="text-sm text-fg-neutral-muted">
        {`${post.regionName} · ${post.workTypeName ?? '작업 무관'}`}
      </p>
      <p className="text-sm text-fg-neutral-muted">
        {`${post.firstAvailableDate} ~ ${post.lastAvailableDate} (${post.availableDayCount}일)`}
      </p>
      <SeekerStats seeker={post.seeker} />
    </li>
  );
}

function SeekerResults({
  params,
  page,
  filtered,
  onPage,
}: {
  params: SeekerSearchParams;
  page: number;
  filtered: boolean;
  onPage: (page: number) => void;
}) {
  const posts = useSeekerPostSearch(params);
  if (posts.isPending) {
    return <SkeletonRows rows={4} />;
  }
  if (posts.isError) {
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
    <div className="flex flex-col gap-4">
      <ul className="flex flex-col gap-4">
        {posts.data.content.map((post) => (
          <SeekerPostCard key={post.id} post={post} />
        ))}
      </ul>
      <div className="flex justify-center">
        <Pagination page={page} totalPages={posts.data.totalPages} onChange={onPage} />
      </div>
    </div>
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
    regionCode: query.values.regionCode ?? '',
    workTypeCode: query.values.workTypeCode ?? '',
    dateFrom: query.values.dateFrom ?? '',
    dateTo: query.values.dateTo ?? '',
    maxWage: query.values.maxWage ?? '',
  };

  function changePage(next: number): void {
    setSearch((current) => {
      const params = new URLSearchParams(current);
      params.set('page', String(next));
      return params;
    });
  }

  return (
    <>
      <FilterBar
        key={JSON.stringify(applied)}
        codes={codes}
        initial={applied}
        urlRangeError={request.kind === 'invalidRange' ? request.message : null}
        onSearch={(values) => setSearch(changeFilters(search, queryChangesOf(values)))}
      />
      {request.kind === 'ready' && (
        <SeekerResults
          params={Object.fromEntries(request.params)}
          page={query.page}
          filtered={Object.keys(query.values).length > 0}
          onPage={changePage}
        />
      )}
    </>
  );
}

export function SeekerSearchPage() {
  const auth = useAuth();
  const codes = useLoadedCodes();
  return (
    <div className={PAGE}>
      <PageHeader
        title="구직자 찾기"
        action={
          auth.status === 'member' && auth.me.memberType === 'USER' ? (
            <LinkButton to="/seekers/new">구직 글 쓰기</LinkButton>
          ) : undefined
        }
      />
      {codes.status === 'loading' && <SkeletonRows />}
      {codes.status === 'error' && <AreaError error={codes.error} onRetry={codes.retry} />}
      {codes.status === 'ready' && <SeekerSearch codes={codes.codes} />}
    </div>
  );
}
