import type { MemberHistory } from '../../api/hooks/useAdminMembers';

type Change = { before?: unknown; after?: unknown };

function isChange(value: unknown): value is Change {
  return typeof value === 'object' && value !== null && ('before' in value || 'after' in value);
}

function textOf(value: unknown): string {
  if (value === null || value === undefined) {
    return '-';
  }
  if (typeof value === 'string' || typeof value === 'number' || typeof value === 'boolean') {
    return String(value);
  }
  return JSON.stringify(value);
}

export function changeLines(changes: MemberHistory['changes']): string[] {
  if (changes === undefined || changes === null) {
    return [];
  }
  return Object.entries(changes).map(([key, value]) => {
    if (!isChange(value)) {
      return `${key}: ${textOf(value)}`;
    }
    if ('before' in value) {
      return `${key}: ${textOf(value.before)} → ${textOf(value.after)}`;
    }
    return `${key}: ${textOf(value.after)}`;
  });
}
