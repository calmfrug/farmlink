import type { ComponentPropsWithoutRef } from 'react';
import { Field } from './Field';

type SelectProps = Omit<ComponentPropsWithoutRef<'select'>, 'id' | 'className' | 'size'> & {
  label: string;
  error?: string | null;
  className?: string;
  mark?: 'required' | 'optional';
  size?: 'medium' | 'large';
};

const SELECT_BASE =
  'block w-full appearance-none rounded-lg bg-white bg-[length:5px_5px,5px_5px] bg-[position:calc(100%-20px)_50%,calc(100%-15px)_50%] bg-no-repeat px-4 pr-10 text-[16px] leading-[22px] text-[var(--seed-color-fg-neutral)] shadow-[inset_0_0_0_1px_var(--seed-color-stroke-neutral-weak)] focus:outline-none focus:shadow-[inset_0_0_0_2px_var(--seed-color-stroke-neutral-contrast)] disabled:bg-[var(--seed-color-bg-disabled)] disabled:text-[var(--seed-color-fg-disabled)] aria-[invalid=true]:shadow-[inset_0_0_0_2px_var(--seed-color-stroke-critical)] bg-[linear-gradient(45deg,transparent_50%,var(--seed-color-fg-neutral-muted)_50%),linear-gradient(135deg,var(--seed-color-fg-neutral-muted)_50%,transparent_50%)]';

export const SELECT = `h-[52px] ${SELECT_BASE}`;
const SELECT_MEDIUM = `h-10 ${SELECT_BASE}`;

export function Select({
  label,
  error,
  className,
  mark,
  size = 'large',
  'aria-describedby': describedBy,
  ...rest
}: SelectProps) {
  const invalid = error !== undefined && error !== null && error !== '';
  return (
    <Field label={label} error={error} className={className} mark={mark} describedBy={describedBy}>
      {(control) => (
        <select
          {...rest}
          {...control}
          aria-invalid={invalid ? true : undefined}
          className={size === 'medium' ? SELECT_MEDIUM : SELECT}
        />
      )}
    </Field>
  );
}
