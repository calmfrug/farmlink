const wonFormat = new Intl.NumberFormat('ko-KR');

export function formatWon(amount: number): string {
  return `${wonFormat.format(amount)}원`;
}

export function formatRating(rating: number | null | undefined): string {
  return typeof rating === 'number' ? rating.toFixed(1) : '-';
}
