const MAX_SHOWN = 99;

export function unreadLabel(count: number | undefined): string | null {
  if (count === undefined || count <= 0) {
    return null;
  }
  return count > MAX_SHOWN ? `${MAX_SHOWN}+` : String(count);
}
