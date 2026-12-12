import { useId, type ComponentPropsWithoutRef } from 'react';

type InputProps = Omit<ComponentPropsWithoutRef<'input'>, 'id'> & {
  label: string;
  error?: string | null;
};

export function Input({ label, error, ...rest }: InputProps) {
  const id = useId();
  void error;
  return (
    <div>
      <label htmlFor={id}>{label}</label>
      <input id={id} {...rest} />
    </div>
  );
}
