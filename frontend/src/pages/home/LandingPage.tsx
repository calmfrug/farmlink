import { useEffect, useRef, useState } from 'react';
import type { Me } from '../../auth/AuthContext';
import { LinkButton } from '../../components/Button';
import { homePath } from '../../routes/safeNext';
import { MotionProvider, Ramp, Reveal, SplitTitle } from './landingMotion';
import { LandingTopBar, type Tone } from './LandingTopBar';
import { CalendarPanel, PostPreview, WorkerPanel } from './LandingPreviews';
import { TrailHost } from './LandingTrail';

const ON_DARK_FILLED =
  '[--seed-color-bg-brand-solid:#f4ede6] [--seed-color-bg-brand-solid-pressed:#ffffff] [--seed-color-fg-on-brand-solid:#404f1d] [--seed-color-stroke-focus-ring:#d4de72]';
const ON_DARK_OUTLINE =
  '[--seed-color-fg-neutral:#f4ede6] [--seed-color-stroke-neutral-weak:rgb(244_237_230/0.4)] [--seed-color-bg-transparent-pressed:rgb(244_237_230/0.1)] [--seed-color-stroke-focus-ring:#d4de72]';

const HERO_TITLE = 'text-[32px] font-bold leading-[42px] md:text-5xl md:leading-[60px]';
const SECTION_TITLE = 'mt-3 text-[28px] font-bold leading-[38px] md:text-[40px] md:leading-[52px]';
const EYEBROW = 'block text-sm font-bold leading-[19px] text-fg-brand';
const STEPS = [
  {
    n: '01',
    title: '지역, 작물, 날짜로 찾기',
    body: '남은 자리와 구인자 평점을 먼저 봐요.',
    delay: 200,
  },
  { n: '02', title: '지원하고 수락 기다리기', body: '수락되면 알림이 와요.', delay: 350 },
  {
    n: '03',
    title: '출근 알리고 정산 받기',
    body: '일한 날짜와 정산 금액을 확인해요.',
    delay: 500,
  },
] as const;
const NOTES = [
  { title: '출근 기록', body: '일한 날짜마다 구인자가 확인해요.', delay: 500 },
  { title: '정산 내역', body: '지급한 금액과 날짜가 남아요.', delay: 600 },
] as const;

const GRID_LINES =
  '[background-image:linear-gradient(to_right,rgb(244_237_230/0.08)_1px,transparent_1px),linear-gradient(to_bottom,rgb(244_237_230/0.08)_1px,transparent_1px)] [background-size:25%_100%,100%_33.3333%]';
const SECTION_LINES =
  'md:[background-image:linear-gradient(to_right,rgb(64_79_29/0.14)_1px,transparent_1px),linear-gradient(to_bottom,rgb(64_79_29/0.14)_1px,transparent_1px)] md:[background-size:25%_100%,100%_50%]';

function useHeaderTone(): { rootRef: React.RefObject<HTMLDivElement | null>; tone: Tone } {
  const rootRef = useRef<HTMLDivElement>(null);
  const [tone, setTone] = useState<Tone>('dark');

  useEffect(() => {
    const root = rootRef.current;
    const header = root?.querySelector('header');
    if (!root || !header) {
      return;
    }
    const sections = Array.from(root.querySelectorAll<HTMLElement>('[data-tone]'));
    const update = (): void => {
      const box = header.getBoundingClientRect();
      const probe = box.top + box.height / 2;
      const under = sections.find((section) => {
        const rect = section.getBoundingClientRect();
        return rect.top <= probe && rect.bottom > probe;
      });
      setTone(under?.dataset.tone === 'light' ? 'light' : 'dark');
    };
    update();
    window.addEventListener('scroll', update, { passive: true });
    return () => window.removeEventListener('scroll', update);
  }, []);

  return { rootRef, tone };
}

export function LandingPage({ member }: { member?: Me }) {
  const { rootRef, tone } = useHeaderTone();
  const start =
    member === undefined
      ? { to: '/signup', label: '가입하기' }
      : { to: homePath(member), label: '내 화면으로' };
  return (
    <MotionProvider>
      <div ref={rootRef}>
        <LandingTopBar tone={tone} {...(member === undefined ? {} : { member })} />
        <main>
          <TrailHost
            aria-label="첫 화면"
            data-tone="dark"
            className="relative -mt-14 flex min-h-[560px] overflow-hidden bg-bg-brand-solid-pressed text-fg-on-brand-solid md:-mt-16 md:min-h-[600px]"
          >
            <div aria-hidden="true" className={`absolute inset-0 ${GRID_LINES}`} />
            <Ramp kind="row" className="absolute inset-x-0 bottom-0 h-5" />
            <div className="relative z-10 mx-auto grid w-full max-w-[1280px] grid-rows-[auto_auto_1fr] px-4 pb-12 pt-20 md:px-8 md:pt-[88px]">
              <SplitTitle
                as="h1"
                lines={['일손이 필요한 농가와', '일하고 싶은 사람을 이어요']}
                className={HERO_TITLE}
              />
              <Reveal
                delay={500}
                className="mt-8 flex flex-col gap-2 border-t border-[rgb(244_237_230/0.35)] pt-4 text-sm leading-[19px] md:flex-row md:justify-between md:gap-6"
              >
                <p className="max-w-[340px]">농업 일손 중개</p>
                <p className="max-w-[340px]">공고 등록부터 정산 확인까지 이어서 처리해요.</p>
              </Reveal>
              <Reveal
                delay={600}
                className="mt-16 flex flex-wrap items-end justify-between gap-6 self-end"
              >
                <p className="max-w-[420px] text-lg leading-6">
                  달력으로 작업일을 골라 공고를 올려요.
                </p>
                <div className="flex w-full gap-2 md:w-auto">
                  <LinkButton
                    to="/jobs"
                    size="lg"
                    className={`${ON_DARK_FILLED} flex-1 md:flex-none`}
                  >
                    공고 둘러보기
                  </LinkButton>
                  <LinkButton
                    to={start.to}
                    variant="outline"
                    size="lg"
                    className={`${ON_DARK_OUTLINE} flex-1 md:flex-none`}
                  >
                    {start.label}
                  </LinkButton>
                </div>
              </Reveal>
            </div>
          </TrailHost>

          <TrailHost
            aria-labelledby="landing-poster"
            data-tone="light"
            className={`relative overflow-hidden bg-bg-layer-basement ${SECTION_LINES}`}
          >
            <div className="relative z-10 mx-auto grid max-w-[1280px] md:min-h-[640px] md:grid-cols-4">
              <div className="flex flex-col px-4 pb-8 pt-14 md:col-span-2 md:px-8 md:py-[72px]">
                <Reveal as="span" className={EYEBROW}>
                  일손 구하기
                </Reveal>
                <SplitTitle
                  as="h2"
                  id="landing-poster"
                  lines={['날짜만 고르면', '공고가 올라가요']}
                  className={`${SECTION_TITLE} text-fg-brand`}
                />
                <Reveal
                  as="p"
                  delay={200}
                  className="mt-auto max-w-[420px] pt-12 text-base leading-[22px] text-fg-neutral-muted"
                >
                  작업일, 일당, 인원을 적으면 공고가 바로 게시돼요. 지원자의 평점과 노쇼 기록을 보고
                  수락할 수 있어요.
                </Reveal>
              </div>
              <CalendarPanel />
              <PostPreview />
            </div>
          </TrailHost>

          <section
            aria-labelledby="landing-worker"
            data-tone="light"
            className="bg-bg-layer-basement"
          >
            <div className="grid md:min-h-[640px] md:grid-cols-2">
              <WorkerPanel />
              <div className="flex flex-col justify-center px-4 py-12 md:px-10 md:py-[72px]">
                <Reveal as="span" className={EYEBROW}>
                  일 찾기
                </Reveal>
                <SplitTitle
                  as="h2"
                  id="landing-worker"
                  lines={['가까운 농가 일을', '골라서 지원해요']}
                  className={`${SECTION_TITLE} text-fg-brand`}
                />
                <ol className="mt-10">
                  {STEPS.map((step) => (
                    <Reveal
                      key={step.n}
                      as="li"
                      delay={step.delay}
                      className="grid grid-cols-[64px_1fr] items-baseline gap-4 border-b border-[rgb(99_111_61/0.35)] py-5 md:grid-cols-[72px_1fr]"
                    >
                      <span className="text-[32px] font-medium leading-[42px] tabular-nums text-[#636f3d]">
                        {step.n}
                      </span>
                      <div>
                        <strong className="block text-lg font-bold leading-6 text-fg-neutral">
                          {step.title}
                        </strong>
                        <span className="mt-1 block text-sm leading-[19px] text-fg-neutral-muted">
                          {step.body}
                        </span>
                      </div>
                    </Reveal>
                  ))}
                </ol>
              </div>
            </div>
          </section>

          <section
            aria-labelledby="landing-closing"
            data-tone="dark"
            className="relative min-h-[560px] overflow-hidden bg-bg-brand-solid-pressed text-fg-on-brand-solid"
          >
            <Ramp
              kind="bars"
              className="absolute bottom-0 right-0 h-40 w-full items-end gap-0.5 md:inset-y-0 md:left-auto md:h-auto md:w-[44%] md:pt-12"
            />
            <div className="relative mx-auto grid max-w-[1280px] gap-8 px-4 pb-52 pt-[72px] md:px-8 md:py-24">
              <SplitTitle
                as="h2"
                id="landing-closing"
                lines={['일손을 구하거나', '일을 찾아요']}
                className={SECTION_TITLE.replace('mt-3 ', '')}
              />
              <Reveal as="p" delay={300} className="max-w-[440px] text-lg leading-6">
                가입할 때 구인자와 작업자를 나누지 않아요.
              </Reveal>
              <Reveal delay={400}>
                <LinkButton to={start.to} size="lg" className={ON_DARK_FILLED}>
                  {start.label}
                </LinkButton>
              </Reveal>
              <div className="flex flex-wrap gap-3">
                {NOTES.map((note) => (
                  <Reveal
                    key={note.title}
                    delay={note.delay}
                    className="w-full rounded-2xl bg-bg-layer-basement p-4 text-fg-neutral md:w-60"
                  >
                    <b className="block text-lg font-bold leading-6 text-fg-brand">{note.title}</b>
                    <span className="mt-6 block text-sm leading-[19px] text-fg-neutral-muted">
                      {note.body}
                    </span>
                  </Reveal>
                ))}
              </div>
            </div>
          </section>
        </main>
        <footer className="bg-bg-brand-solid-pressed text-fg-on-brand-solid">
          <div className="mx-auto max-w-[1280px] px-4 py-7 text-sm md:px-8">
            farmlink는 포트폴리오용 데모 서비스예요.
          </div>
        </footer>
      </div>
    </MotionProvider>
  );
}
