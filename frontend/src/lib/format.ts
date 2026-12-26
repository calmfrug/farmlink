const wonFormat = new Intl.NumberFormat('ko-KR');

export function formatWon(amount: number): string {
  return `${wonFormat.format(amount)}원`;
}

export function withSeparators(amount: string): string {
  return /^\d+$/.test(amount) ? wonFormat.format(Number(amount)) : amount;
}

export function formatRating(rating: number | null | undefined): string {
  return typeof rating === 'number' ? rating.toFixed(1) : '-';
}

export function ratingDetail(rating: number | null | undefined): string | null {
  return typeof rating === 'number' ? `평점 ${formatRating(rating)}` : null;
}
