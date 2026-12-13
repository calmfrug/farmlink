import { Link } from 'react-router-dom';
import { Badge } from '../../components/Badge';
import { LinkButton } from '../../components/Button';
import { LINK } from '../../components/styles';
import { ATTENDANCE, JOB_STATUS, SETTLEMENT_STATUS, type BadgeLabel } from '../../lib/labels';

type PreviewRow = { left: string; right?: string; badge?: BadgeLabel };

const SECTION_TITLE = 'text-2xl font-bold tracking-tight sm:text-3xl';
const LINK_BUTTON_WIDTH = 'w-full sm:w-auto';

function Preview({ rows }: { rows: readonly PreviewRow[] }) {
  return (
    <div aria-hidden="true" className="flex flex-col gap-2 rounded-3xl bg-bg p-6">
      {rows.map((row) => (
        <div
          key={row.left}
          className="flex items-center justify-between rounded-xl bg-surface px-4 py-3 text-sm"
        >
          <span>{row.left}</span>
          <span className="flex items-center gap-2">
            {row.right !== undefined && <span className="tabular-nums">{row.right}</span>}
            {row.badge !== undefined && <Badge {...row.badge} />}
          </span>
        </div>
      ))}
    </div>
  );
}

function Feature({
  title,
  description,
  rows,
  previewFirst = false,
}: {
  title: readonly [string, string];
  description: string;
  rows: readonly PreviewRow[];
  previewFirst?: boolean;
}) {
  return (
    <section className="grid gap-8 rounded-3xl bg-surface p-6 sm:grid-cols-2 sm:items-center sm:p-10">
      <div>
        <h2 className={SECTION_TITLE}>
          {title[0]} <br />
          {title[1]}
        </h2>
        <p className="mt-4 text-base text-text-sub">{description}</p>
      </div>
      <div className={previewFirst ? 'sm:order-first' : undefined}>
        <Preview rows={rows} />
      </div>
    </section>
  );
}

export function LandingPage() {
  return (
    <>
      <section className="pt-12 pb-10 sm:pt-20 sm:pb-16">
        <h1 className="text-4xl font-bold tracking-tight sm:text-5xl">
          일손이 필요한 농가와 <br />
          일할 사람을 잇습니다
        </h1>
        <p className="mt-4 text-lg text-text-sub">
          모집부터 출근 확인, 정산 기록까지 한 곳에서 처리합니다. 한 계정으로 일손을 구할 수도,
          일하러 갈 수도 있습니다.
        </p>
        <div className="mt-8 flex flex-col gap-2 sm:flex-row">
          <LinkButton to="/jobs" size="lg" className={LINK_BUTTON_WIDTH}>
            공고 둘러보기
          </LinkButton>
          <LinkButton to="/signup" variant="secondary" size="lg" className={LINK_BUTTON_WIDTH}>
            가입하기
          </LinkButton>
        </div>
      </section>
      <div className="flex flex-col gap-6">
        <Feature
          title={['작업일만 고르면', '공고가 올라갑니다']}
          description="달력에서 작업일을 여러 날 고르고 일당과 모집 인원을 적으세요. 관리자가 확인하면 게시되고, 지원자의 등급·평점·노쇼 횟수를 보고 수락합니다."
          rows={[
            { left: '작업일', right: '12/16 · 12/17 · 12/18' },
            { left: '일당', right: '130,000원' },
            { left: '모집 인원', right: '3명', badge: JOB_STATUS.PENDING },
          ]}
        />
        <Feature
          title={['가까운 농가의 일을', '찾아 지원하세요']}
          description="지역·작물·작업 종류·작업일로 공고를 찾고, 남은 인원과 구인자의 등급·평점을 보고 지원합니다."
          rows={[
            { left: '사과 수확 일손 구합니다', badge: JOB_STATUS.OPEN },
            { left: '경북 청송 · 사과 · 수확 · 12/16 외 2일' },
            { left: '일당 130,000원', right: '남은 2/3명' },
          ]}
          previewFirst
        />
        <Feature
          title={['출근 확인과 정산 기록을', '한 곳에서']}
          description="작업자는 근무 당일 출근을 신고하고, 구인자는 날짜별로 출근을 확인합니다. 근무가 끝나면 정산 기록이 남고 서로 평가를 남깁니다."
          rows={[
            { left: '12/16', badge: ATTENDANCE.ATTENDED },
            { left: '12/17', badge: ATTENDANCE.ATTENDED },
            { left: '12/18', badge: ATTENDANCE.ATTENDED },
            { left: '정산 390,000원', badge: SETTLEMENT_STATUS.PAID },
          ]}
        />
      </div>
      <section className="mt-6 rounded-3xl bg-surface p-6 sm:p-10">
        <h2 className={SECTION_TITLE}>한 계정으로 시작하세요</h2>
        <LinkButton
          to="/signup"
          variant="secondary"
          size="lg"
          className={`mt-6 ${LINK_BUTTON_WIDTH}`}
        >
          가입하기
        </LinkButton>
        <p className="mt-4 text-sm text-text-sub">
          이미 계정이 있나요?{' '}
          <Link to="/login" className={LINK}>
            로그인
          </Link>
        </p>
      </section>
      <footer className="py-10 text-sm text-text-muted">
        farmlink · 포트폴리오용 데모 서비스입니다.
      </footer>
    </>
  );
}
