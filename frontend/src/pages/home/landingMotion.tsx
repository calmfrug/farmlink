import {
  createContext,
  createElement,
  Fragment,
  useContext,
  useEffect,
  useRef,
  useState,
  type ReactNode,
} from 'react';
import { BAR_COLOR, BAR_HEIGHT, GROW_DELAY, GROW_DELAY_LATE, RAMP_COLOR } from './landingTables';

type Kind = 'appear' | 'grow';
type Observe = (element: Element, kind: Kind, onShow: () => void) => () => void;

const MotionContext = createContext<Observe | null>(null);

const APPEAR_ROOT_MARGIN = '0px 0px -10% 0px';
const EASE_ENTER = '[transition-timing-function:cubic-bezier(0,0,0.15,1)]';
const REVEAL = `[transition-property:opacity,transform] [transition-duration:1100ms,1300ms] ${EASE_ENTER} data-[reveal=hidden]:translate-y-5 data-[reveal=hidden]:opacity-0`;
const WORD = `inline-block [transition-property:opacity,transform] [transition-duration:1000ms,1200ms] ${EASE_ENTER} group-data-[reveal=hidden]/title:translate-y-[0.18em] group-data-[reveal=hidden]/title:opacity-0`;
const GROW = `flex-1 origin-bottom [transition-property:transform] [transition-duration:1200ms] ${EASE_ENTER} group-data-[reveal=hidden]/ramp:scale-y-0`;

const DELAY = {
  0: 'delay-[0ms]',
  100: 'delay-[100ms]',
  200: 'delay-[200ms]',
  300: 'delay-[300ms]',
  350: 'delay-[350ms]',
  400: 'delay-[400ms]',
  500: 'delay-[500ms]',
  600: 'delay-[600ms]',
} as const;
const WORD_DELAY = [
  'delay-[0ms]',
  'delay-[80ms]',
  'delay-[160ms]',
  'delay-[240ms]',
  'delay-[320ms]',
  'delay-[400ms]',
  'delay-[480ms]',
  'delay-[560ms]',
] as const;

function motionAllowed(): boolean {
  return (
    typeof IntersectionObserver !== 'undefined' &&
    !window.matchMedia('(prefers-reduced-motion: reduce)').matches
  );
}

class RevealObservers {
  private appear: IntersectionObserver | undefined;
  private grow: IntersectionObserver | undefined;
  private readonly pending = new Map<Element, { kind: Kind; onShow: () => void }>();

  observe: Observe = (element, kind, onShow) => {
    this.pending.set(element, { kind, onShow });
    this.observerOf(kind).observe(element);
    return () => {
      this.pending.delete(element);
      this[kind]?.unobserve(element);
    };
  };

  disconnect(): void {
    this.appear?.disconnect();
    this.grow?.disconnect();
    this.appear = undefined;
    this.grow = undefined;
    this.pending.clear();
  }

  private observerOf(kind: Kind): IntersectionObserver {
    const show = (entries: IntersectionObserverEntry[]) => this.show(entries);
    if (kind === 'appear') {
      return (this.appear ??= new IntersectionObserver(show, { rootMargin: APPEAR_ROOT_MARGIN }));
    }
    return (this.grow ??= new IntersectionObserver(show));
  }

  private show(entries: IntersectionObserverEntry[]): void {
    for (const entry of entries) {
      const target = this.pending.get(entry.target);
      if (!entry.isIntersecting || target === undefined) {
        continue;
      }
      this.pending.delete(entry.target);
      this[target.kind]?.unobserve(entry.target);
      target.onShow();
    }
  }
}

export function MotionProvider({ children }: { children: ReactNode }) {
  const [allowed] = useState(motionAllowed);
  const [observers] = useState(() => new RevealObservers());

  useEffect(() => () => observers.disconnect(), [observers]);

  return (
    <MotionContext.Provider value={allowed ? observers.observe : null}>
      {children}
    </MotionContext.Provider>
  );
}

function useReveal<T extends Element>(kind: Kind) {
  const observe = useContext(MotionContext);
  const ref = useRef<T>(null);
  const [shown, setShown] = useState(false);

  useEffect(() => {
    if (observe === null || ref.current === null) {
      return;
    }
    return observe(ref.current, kind, () => setShown(true));
  }, [observe, kind]);

  const attrs = observe === null ? {} : { 'data-reveal': shown ? 'shown' : 'hidden' };
  return { ref, attrs };
}

type RevealProps = {
  as?: 'div' | 'p' | 'span' | 'li';
  delay?: keyof typeof DELAY;
  decorative?: boolean;
  className?: string;
  children: ReactNode;
};

export function Reveal({
  as = 'div',
  delay = 0,
  decorative = false,
  className = '',
  children,
}: RevealProps) {
  const { ref, attrs } = useReveal<HTMLElement>('appear');
  return createElement(
    as,
    {
      ref,
      'aria-hidden': decorative ? 'true' : undefined,
      ...attrs,
      className: `${REVEAL} ${DELAY[delay]} ${className}`,
    },
    children,
  );
}

function shuffled(count: number): number[] {
  const order = Array.from({ length: count }, (_, index) => index);
  for (let i = order.length - 1; i > 0; i--) {
    const j = Math.floor(Math.random() * (i + 1));
    [order[i], order[j]] = [order[j], order[i]];
  }
  return order;
}

type SplitTitleProps = {
  as: 'h1' | 'h2';
  id?: string;
  lines: readonly [string, string];
  className: string;
};

export function SplitTitle({ as: Heading, id, lines, className }: SplitTitleProps) {
  const { ref, attrs } = useReveal<HTMLHeadingElement>('appear');
  const words = lines.map((line) => line.split(' '));
  const [order] = useState(() => shuffled(words.flat().length));
  let index = 0;
  return (
    <Heading ref={ref} id={id} {...attrs} className={`group/title ${className}`}>
      {words.map((lineWords, lineIndex) => (
        <Fragment key={lines[lineIndex]}>
          {lineIndex > 0 && ' '}
          <span className="block">
            {lineWords.map((word, wordIndex) => (
              <Fragment key={word}>
                {wordIndex > 0 && ' '}
                <span className={`${WORD} ${WORD_DELAY[order[index++]]}`}>{word}</span>
              </Fragment>
            ))}
          </span>
        </Fragment>
      ))}
    </Heading>
  );
}

export function Ramp({ kind, className }: { kind: 'row' | 'bars'; className: string }) {
  const { ref, attrs } = useReveal<HTMLDivElement>('grow');
  const delays = kind === 'row' ? GROW_DELAY_LATE : GROW_DELAY;
  return (
    <div ref={ref} aria-hidden="true" {...attrs} className={`group/ramp flex ${className}`}>
      {delays.map((delay, index) => (
        <i
          key={delay}
          className={`${GROW} ${delay} ${kind === 'row' ? RAMP_COLOR[index] : `${BAR_COLOR[index]} ${BAR_HEIGHT[index]}`}`}
        />
      ))}
    </div>
  );
}
