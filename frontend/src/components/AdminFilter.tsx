import type { FormEvent, ReactNode, Ref } from 'react';
import { Button } from './Button';
import { FieldAction } from './Field';

export function AdminFilter({
  label,
  highlighted = false,
  note,
  quick,
  ref,
  onSubmit,
  children,
}: {
  label: string;
  highlighted?: boolean;
  note?: ReactNode;
  quick?: ReactNode;
  ref?: Ref<HTMLFormElement>;
  onSubmit: () => void;
  children: ReactNode;
}) {
  function submit(event: FormEvent<HTMLFormElement>): void {
    event.preventDefault();
    onSubmit();
  }
  return (
    <form
      ref={ref}
      className="admin-filter"
      aria-label={label}
      noValidate
      onSubmit={submit}
      data-highlighted={highlighted ? 'true' : undefined}
    >
      <div className="admin-fields">
        {children}
        <FieldAction>
          <Button type="submit" variant="secondary">
            검색
          </Button>
        </FieldAction>
      </div>
      {note}
      {quick !== undefined && <div className="admin-quick">{quick}</div>}
    </form>
  );
}
