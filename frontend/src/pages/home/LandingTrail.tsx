import { useEffect, useRef, useState, type ComponentPropsWithoutRef, type MouseEvent } from 'react';
import { TRAIL_COLOR, TRAIL_LEFT, TRAIL_TOP } from './landingTables';

type Cell = { col: number; row: number; lit: boolean };

const CELL_VW = 5;
const LIT_HOLD_MS = 200;

function hoversWithFinePointer(): boolean {
  return (
    window.matchMedia('(hover: hover) and (pointer: fine)').matches &&
    window.matchMedia('(min-width: 768px)').matches &&
    !window.matchMedia('(prefers-reduced-motion: reduce)').matches
  );
}

export function TrailHost({ children, ...rest }: ComponentPropsWithoutRef<'section'>) {
  const [cells, setCells] = useState<Cell[]>([]);
  const timers = useRef(new Map<string, number>());

  useEffect(() => {
    const pending = timers.current;
    return () => pending.forEach((timer) => window.clearTimeout(timer));
  }, []);

  function onMouseMove(event: MouseEvent<HTMLElement>): void {
    if (!hoversWithFinePointer()) {
      return;
    }
    const box = event.currentTarget.getBoundingClientRect();
    const size = (window.innerWidth * CELL_VW) / 100;
    const col = Math.floor((event.clientX - box.left) / size);
    const row = Math.floor((event.clientY - box.top) / size);
    if (col < 0 || col >= TRAIL_LEFT.length || row < 0 || row >= TRAIL_TOP.length) {
      return;
    }
    const key = `${col}:${row}`;
    setCells((current) =>
      current.some((cell) => cell.col === col && cell.row === row)
        ? current.map((cell) =>
            cell.col === col && cell.row === row && !cell.lit ? { ...cell, lit: true } : cell,
          )
        : [...current, { col, row, lit: true }],
    );
    window.clearTimeout(timers.current.get(key));
    timers.current.set(
      key,
      window.setTimeout(() => {
        timers.current.delete(key);
        setCells((current) =>
          current.map((cell) =>
            cell.col === col && cell.row === row ? { ...cell, lit: false } : cell,
          ),
        );
      }, LIT_HOLD_MS),
    );
  }

  function onEnd(done: Cell): void {
    if (done.lit) {
      return;
    }
    setCells((current) =>
      current.filter((cell) => cell.lit || cell.col !== done.col || cell.row !== done.row),
    );
  }

  return (
    <section {...rest} onMouseMove={onMouseMove}>
      <div aria-hidden="true" className="pointer-events-none absolute inset-0 z-0">
        {cells.map((cell) => (
          <b
            key={`${cell.col}:${cell.row}`}
            data-trail-cell
            data-lit={cell.lit}
            onAnimationEnd={() => onEnd(cell)}
            className={`absolute size-[5vw] ${cell.lit ? 'animate-trail-in' : 'animate-trail-out'} opacity-0 ${TRAIL_LEFT[cell.col]} ${TRAIL_TOP[cell.row]} ${TRAIL_COLOR[cell.col]}`}
          />
        ))}
      </div>
      {children}
    </section>
  );
}
