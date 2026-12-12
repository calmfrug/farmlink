import { useId, type ReactNode } from 'react';
import { LABEL } from './styles';

type FieldControl = {
  id: string;
  invalid: boolean;
  'aria-invalid': true | undefined;
  'aria-describedby': string | undefined;
};

type FieldProps = {
  label: string;
  error?: string | null;
  className?: string;
  describedBy?: string;
  children: (control: FieldControl) => ReactNode;
};

function joinIds(...ids: (string | undefined)[]): string | undefined {
  const joined = ids.filter((id) => id !== undefined && id !== '').join(' ');
  return joined === '' ? undefined : joined;
}

export function Field({ label, error, className, describedBy, children }: FieldProps) {
  const id = useId();
  const errorId = `${id}-error`;
  const invalid = error !== undefined && error !== null && error !== '';
  return (
    <div className={className}>
      <label htmlFor={id} className={LABEL}>
        {label}
      </label>
      {children({
        id,
        invalid,
        'aria-invalid': invalid ? true : undefined,
        'aria-describedby': joinIds(describedBy, invalid ? errorId : undefined),
      })}
      {invalid && (
        <p id={errorId} className="mt-2 text-sm text-danger">
          {error}
        </p>
      )}
    </div>
  );
}
