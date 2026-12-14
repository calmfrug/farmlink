import { useState, type ComponentPropsWithoutRef, type MouseEvent } from 'react';
import { TRAIL_COLOR, TRAIL_LEFT, TRAIL_TOP } from './landingTables';

type Cell = { col: number; row: number; hit: number };

const CELL_VW = 5;

function hoversWithFinePointer(): boolean {
  return (
    window.matchMedia('(hover: hover) and (pointer: fine)').matches &&
    window.matchMedia('(min-width: 768px)').matches &&
    !window.matchMedia('(prefers-reduced-motion: reduce)').matches
  );
}

export function TrailHost({ children, ...rest }: ComponentPropsWithoutRef<'section'>) {
  const [cells, setCells] = useState<Cell[]>([]);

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
    setCells((current) => [
      ...current.filter((cell) => cell.col !== col || cell.row !== row),
      { col, row, hit: event.timeStamp },
    ]);
  }

  function onEnd(done: Cell): void {
    setCells((current) => current.filter((cell) => cell !== done));
  }

  return (
    <section {...rest} onMouseMove={onMouseMove}>
      <div aria-hidden="true" className="pointer-events-none absolute inset-0 z-0">
        {cells.map((cell) => (
          <b
            key={`${cell.col}:${cell.row}:${cell.hit}`}
            data-trail-cell
            onAnimationEnd={() => onEnd(cell)}
            className={`absolute size-[5vw] animate-trail opacity-0 ${TRAIL_LEFT[cell.col]} ${TRAIL_TOP[cell.row]} ${TRAIL_COLOR[cell.col]}`}
          />
        ))}
      </div>
      {children}
    </section>
  );
}
