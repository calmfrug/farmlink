import { useState } from 'react';
import { useSearchParams } from 'react-router-dom';
import {
  useGradeHistory,
  useGradeProgress,
  type GradeHistoryItem,
  type GradeProgress,
} from '../../api/hooks/useMe';
import type { Me } from '../../auth/AuthContext';
import { QueryArea } from '../../components/QueryArea';
import { EmptyState } from '../../components/EmptyState';
import { Pagination } from '../../components/Pagination';
import { ListBusy } from '../../components/ListBusy';
import { formatDateTime, todayKst } from '../../lib/date';
import { formatRating } from '../../lib/format';
import { GRADE_CHANGE_TYPE, gradeLabel } from '../../lib/labels';
import { parseListQuery, type ListSchema } from '../../lib/listParams';
import { usePageChange } from '../../lib/usePageChange';
import { Lines } from '../../components/Lines';

const HISTORY_LIST: ListSchema<'/api/members/me/grade-history'> = { fields: {} };

function HistoryRow({ item }: { item: GradeHistoryItem }) {
  return (
    <li>
      <b>
        {gradeLabel(item.beforeGrade)} → {gradeLabel(item.afterGrade)}
      </b>
      <p className="sub">
        {[
          item.createdAt === undefined ? undefined : formatDateTime(item.createdAt),
          item.changeType === undefined ? undefined : GRADE_CHANGE_TYPE[item.changeType],
        ]
          .filter((text) => text !== undefined)
          .join(' ')}
      </p>
      {typeof item.reason === 'string' && <Lines text={item.reason} />}
    </li>
  );
}

function ProgressLine({
  name,
  value,
  met,
  bar,
}: {
  name: string;
  value: string;
  met: boolean | undefined;
  bar?: { value: number; max: number };
}) {
  return (
    <li>
      {name} <b>{`${value} ${met === true ? '충족' : '미충족'}`}</b>
      {bar !== undefined && <progress aria-hidden="true" value={bar.value} max={bar.max} />}
    </li>
  );
}

function ProgressLines({ progress }: { progress: GradeProgress }) {
  const { next, nextMet } = progress;
  if (next === undefined || next === null) {
    return null;
  }
  const rating =
    progress.avgRating === null || progress.avgRating === undefined
      ? '평가 없음'
      : formatRating(progress.avgRating);
  return (
    <ul className="grade-lines">
      <ProgressLine
        name="최근 1년 완료"
        value={`${progress.completedCount} / ${next.minCompleted}건`}
        met={nextMet?.completed}
        bar={{ value: progress.completedCount, max: next.minCompleted }}
      />
      {next.minRating !== undefined && next.minRating !== null && (
        <ProgressLine
          name="최근 1년 평점"
          value={`${rating} / ${formatRating(next.minRating)} 이상`}
          met={nextMet?.rating}
          bar={{ value: progress.avgRating ?? 0, max: next.minRating }}
        />
      )}
      {next.maxPenalty !== undefined && next.maxPenalty !== null && (
        <ProgressLine
          name="최근 90일 감점"
          value={`${progress.penalty} / ${next.maxPenalty} 이하`}
          met={nextMet?.penalty}
        />
      )}
    </ul>
  );
}

function GradeProgressArea() {
  const progress = useGradeProgress();
  return (
    <QueryArea query={progress}>
      {(data) => {
        const lockedUntil = data.gradeLockedUntil;
        return (
          <>
            <h2>
              {data.next
                ? `다음 등급 ${gradeLabel(data.next.gradeCode)}까지`
                : '가장 높은 등급이에요.'}
            </h2>
            <ProgressLines progress={data} />
            <p className="sub">
              등급은 매일 새벽에 다시 계산해요. 최근 1년 실적과 최근 90일 감점으로 정해요.
            </p>
            <p className="sub">
              완료는 함께 일한 회원 수로 세요. 가입한 지 7일이 안 된 회원과 한 일과 그 회원이 남긴
              평가는 빼요.
            </p>
            {typeof lockedUntil === 'string' && lockedUntil >= todayKst() && (
              <p className="sub">{`관리자가 지정한 등급이라 ${lockedUntil}까지 바뀌지 않아요.`}</p>
            )}
          </>
        );
      }}
    </QueryArea>
  );
}

function GradeHistory() {
  const [search] = useSearchParams();
  const { page } = parseListQuery(search, HISTORY_LIST);
  const history = useGradeHistory({ page: page - 1 });
  const changePage = usePageChange();

  return (
    <QueryArea query={history}>
      {(data) => {
        const items = data.content ?? [];
        if ((data.totalElements ?? items.length) === 0) {
          return <EmptyState message="등급 변경 이력이 없어요." />;
        }
        return (
          <ListBusy busy={history.isPlaceholderData}>
            <ul className="grade-history">
              {items.map((item, index) => (
                <HistoryRow key={item.id ?? index} item={item} />
              ))}
            </ul>
            <Pagination
              page={page}
              totalPages={data.totalPages ?? 0}
              isCompact
              onChange={changePage}
            />
          </ListBusy>
        );
      }}
    </QueryArea>
  );
}

export function GradeSection({ me }: { me: Me }) {
  const [search] = useSearchParams();
  const [toggled, setToggled] = useState<boolean | null>(null);
  const lockedUntil = me.gradeLockedUntil;
  return (
    <section className="grade">
      <p>지금 등급</p>
      <strong>{gradeLabel(me.gradeCode)}</strong>
      {typeof lockedUntil === 'string' && lockedUntil >= todayKst() && (
        <p className="sub">{`${lockedUntil}까지 관리자 지정`}</p>
      )}
      <GradeProgressArea />
      <details
        open={toggled ?? search.has('page')}
        onToggle={(event) => setToggled(event.currentTarget.open)}
      >
        <summary>등급 이력</summary>
        <GradeHistory />
      </details>
    </section>
  );
}
