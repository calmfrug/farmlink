import type { ComponentPropsWithoutRef } from 'react';

type ButtonProps = ComponentPropsWithoutRef<'button'> & {
  variant?: 'primary' | 'secondary' | 'danger';
  size?: 'md' | 'lg';
};

export function Button({ variant = 'primary', size = 'md', ...rest }: ButtonProps) {
  void variant;
  void size;
  return <button type="button" {...rest} />;
}
