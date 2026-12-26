const MAX_CELLS = 10;

function filledCells(filled: number, total: number, cells: number): number {
  if (filled <= 0) {
    return 0;
  }
  if (filled >= total) {
    return cells;
  }
  return Math.min(cells - 1, Math.max(1, Math.round((filled / total) * cells)));
}

export function SeatBar({ filled, total }: { filled: number; total: number }) {
  const cells = Math.min(total, MAX_CELLS);
  const shown = filledCells(filled, total, cells);
  return (
    <div className="seat-bar" role="img" aria-label={`${total}명 중 ${filled}명`}>
      {Array.from({ length: cells }, (_, index) => (
        <i key={index} className={index < shown ? 'seat-filled' : undefined} />
      ))}
    </div>
  );
}
