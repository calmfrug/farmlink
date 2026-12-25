export const DRAFT_KEPT_MS = 30 * 60 * 1000;
export const DRAFT_RESTORED = '로그아웃되기 전에 쓰던 내용을 불러왔어요.';

const KEY_PREFIX = 'draft.';

export type DraftContent = {
  memberId: number;
  requestKey: string;
  values: Record<string, unknown>;
};

type StoredDraft = DraftContent & { savedAt: number };

const openForms = new Map<string, DraftContent>();

function withStorage<T>(fallback: T, work: (storage: Storage) => T): T {
  try {
    return work(sessionStorage);
  } catch {
    return fallback;
  }
}

function isStoredDraft(value: unknown): value is StoredDraft {
  return (
    typeof value === 'object' &&
    value !== null &&
    'memberId' in value &&
    typeof value.memberId === 'number' &&
    'savedAt' in value &&
    typeof value.savedAt === 'number' &&
    'requestKey' in value &&
    typeof value.requestKey === 'string' &&
    'values' in value &&
    typeof value.values === 'object' &&
    value.values !== null
  );
}

function readFresh(storage: Storage, key: string): StoredDraft | null {
  try {
    const stored: unknown = JSON.parse(storage.getItem(key) ?? 'null');
    return isStoredDraft(stored) && Date.now() - stored.savedAt < DRAFT_KEPT_MS ? stored : null;
  } catch {
    return null;
  }
}

export function msToNextExpiry(): number | null {
  const savedAt = withStorage<number[]>([], (storage) =>
    Object.keys(storage)
      .filter((key) => key.startsWith(KEY_PREFIX))
      .flatMap((key) => readFresh(storage, key)?.savedAt ?? []),
  );
  return savedAt.length === 0 ? null : Math.min(...savedAt) + DRAFT_KEPT_MS - Date.now();
}

export function trackOpenForm(name: string, content: DraftContent): () => void {
  openForms.set(name, content);
  return () => openForms.delete(name);
}

export function saveOpenForms(): void {
  withStorage(undefined, (storage) => {
    for (const [name, content] of openForms) {
      const draft: StoredDraft = { ...content, savedAt: Date.now() };
      storage.setItem(KEY_PREFIX + name, JSON.stringify(draft));
    }
  });
}

export function readDraft(name: string, memberId: number): DraftContent | null {
  const draft = withStorage(null, (storage) => readFresh(storage, KEY_PREFIX + name));
  return draft?.memberId === memberId ? draft : null;
}

export function removeDraft(name: string): void {
  withStorage(undefined, (storage) => storage.removeItem(KEY_PREFIX + name));
}

export function removeDrafts(keep: (draft: DraftContent) => boolean = () => false): void {
  withStorage(undefined, (storage) => {
    for (const key of Object.keys(storage).filter((name) => name.startsWith(KEY_PREFIX))) {
      const draft = readFresh(storage, key);
      if (draft === null || !keep(draft)) {
        storage.removeItem(key);
      }
    }
  });
}
