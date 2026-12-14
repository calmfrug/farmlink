import { Field as SeedField } from '@seed-design/react';
import { useId, type ReactNode } from 'react';

type FieldProps = {
  label: string;
  error?: string | null;
  hint?: string;
  className?: string;
  mark?: 'required' | 'optional';
  count?: { current: number; max: number };
  describedBy?: string;
  children: (control: { id: string; 'aria-describedby': string | undefined }) => ReactNode;
};

function joinIds(...ids: (string | undefined)[]): string | undefined {
  const joined = ids.filter((id) => id !== undefined && id !== '').join(' ');
  return joined === '' ? undefined : joined;
}

export function FieldAction({ children }: { children: ReactNode }) {
  return (
    <SeedField.Root className="w-fit shrink-0">
      <SeedField.Header aria-hidden="true" className="invisible px-0">
        <SeedField.Label>&nbsp;</SeedField.Label>
      </SeedField.Header>
      <div className="flex gap-2">{children}</div>
    </SeedField.Root>
  );
}

export function Field({
  label,
  error,
  hint,
  className,
  mark,
  count,
  describedBy,
  children,
}: FieldProps) {
  const id = useId();
  const hintId = `${id}-hint`;
  const errorId = `${id}-error`;
  const labelFor = { htmlFor: id };
  const invalid = error !== undefined && error !== null && error !== '';
  const hintShown = hint !== undefined && hint !== '' && !invalid;
  return (
    <SeedField.Root invalid={invalid} required={mark === 'required'} className={className}>
      <SeedField.Header className="px-0">
        <SeedField.Label {...labelFor}>
          {label}
          {mark === 'required' && <SeedField.RequiredIndicator />}
          {mark === 'optional' && <SeedField.IndicatorText>(선택)</SeedField.IndicatorText>}
        </SeedField.Label>
      </SeedField.Header>
      {children({
        id,
        'aria-describedby': joinIds(
          describedBy,
          hintShown ? hintId : undefined,
          invalid ? errorId : undefined,
        ),
      })}
      {(hintShown || invalid || count !== undefined) && (
        <SeedField.Footer className="px-0">
          {hintShown && <SeedField.Description id={hintId}>{hint}</SeedField.Description>}
          {invalid && <SeedField.ErrorMessage id={errorId}>{error}</SeedField.ErrorMessage>}
          {count !== undefined && <SeedField.CharacterCount {...count} />}
        </SeedField.Footer>
      )}
    </SeedField.Root>
  );
}
