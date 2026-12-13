import type { ComponentPropsWithoutRef } from 'react';
import { PRESS, TRANSITION } from './styles';

type ButtonProps = ComponentPropsWithoutRef<'button'> & {
  variant?: 'primary' | 'secondary' | 'danger';
  size?: 'md' | 'lg';
};

const BASE =
  'inline-flex items-center justify-center rounded-xl font-semibold disabled:cursor-not-allowed disabled:opacity-50 disabled:active:scale-100';

const VARIANT = {
  primary:
    'bg-accent text-white hover:bg-accent-hover focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-accent focus-visible:ring-offset-2',
  secondary:
    'bg-tint text-text hover:bg-tint-strong focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-accent',
  danger:
    'bg-danger text-white hover:opacity-90 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-danger focus-visible:ring-offset-2 disabled:hover:opacity-50',
} as const;

const SIZE = {
  md: 'h-10 px-4 text-sm',
  lg: 'h-14 px-6 text-base',
} as const;

export function buttonClass(
  variant: keyof typeof VARIANT = 'primary',
  size: keyof typeof SIZE = 'md',
): string {
  return `${BASE} ${VARIANT[variant]} ${SIZE[size]} ${TRANSITION} ${PRESS}`;
}

export function Button({
  variant = 'primary',
  size = 'md',
  type = 'button',
  className = '',
  ...rest
}: ButtonProps) {
  return (
    <button type={type} className={`${buttonClass(variant, size)} ${className}`.trim()} {...rest} />
  );
}
