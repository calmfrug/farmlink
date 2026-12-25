import { useContext, useEffect, useState } from 'react';
import { AuthContext } from '../auth/AuthContext';
import { readDraft, removeDraft } from './draft';

export type FormDraft = {
  name: string;
  memberId: number | null;
  requestKey: string;
  values: Readonly<Record<string, unknown>>;
};

export function useDraft(name: string, editable?: readonly string[]): FormDraft {
  const auth = useContext(AuthContext);
  const [draft] = useState((): FormDraft => {
    const memberId = auth?.status === 'member' ? (auth.me.id ?? null) : null;
    const saved = memberId === null ? null : readDraft(name, memberId);
    return {
      name,
      memberId,
      requestKey: saved?.requestKey ?? crypto.randomUUID(),
      values: Object.fromEntries(
        Object.entries(saved?.values ?? {}).filter(([key]) => editable?.includes(key) ?? true),
      ),
    };
  });
  useEffect(() => removeDraft(draft.name), [draft]);
  return draft;
}
