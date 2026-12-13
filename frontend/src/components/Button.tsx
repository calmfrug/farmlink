import type { ComponentPropsWithRef } from 'react';
import { Link, type LinkProps } from 'react-router-dom';
import { ActionButton } from '../../seed-design/ui/action-button';

type ButtonVariant = 'primary' | 'secondary' | 'danger' | 'outline' | 'ghost';
type ButtonSize = 'sm' | 'md' | 'lg';

type ButtonStyle = { variant?: ButtonVariant; size?: ButtonSize };

type ButtonProps = Omit<ComponentPropsWithRef<'button'>, 'color'> &
  ButtonStyle & { pending?: boolean };

const VARIANT = {
  primary: 'brandSolid',
  secondary: 'neutralWeak',
  danger: 'criticalSolid',
  outline: 'neutralOutline',
  ghost: 'ghost',
} as const;

const SIZE = { sm: 'small', md: 'medium', lg: 'large' } as const;

export function Button({
  variant = 'primary',
  size = 'md',
  type = 'button',
  pending = false,
  disabled = false,
  ...rest
}: ButtonProps) {
  return (
    <ActionButton
      {...rest}
      type={type}
      variant={VARIANT[variant]}
      size={SIZE[size]}
      loading={pending}
      disabled={disabled || pending}
      aria-busy={pending ? true : undefined}
    />
  );
}

export function LinkButton({
  variant = 'primary',
  size = 'md',
  children,
  ...rest
}: LinkProps & ButtonStyle) {
  return (
    <ActionButton asChild variant={VARIANT[variant]} size={SIZE[size]}>
      <Link {...rest}>{children}</Link>
    </ActionButton>
  );
}
