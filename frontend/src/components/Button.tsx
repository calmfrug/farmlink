import {
  Button as AstryxButton,
  type ButtonProps as AstryxButtonProps,
} from '@astryxdesign/core/Button';

type ButtonVariant = 'primary' | 'secondary' | 'danger' | 'outline' | 'ghost';
type ButtonStyle = { variant?: ButtonVariant; size?: AstryxButtonProps['size'] };

type ButtonProps = Omit<
  AstryxButtonProps,
  'label' | 'variant' | 'size' | 'isDisabled' | 'isLoading' | 'children' | 'href' | 'as'
> &
  ButtonStyle & { children: string; pending?: boolean; disabled?: boolean };

const VARIANT = {
  primary: 'primary',
  secondary: 'secondary',
  danger: 'destructive',
  outline: 'secondary',
  ghost: 'ghost',
} as const;

export function Button({
  variant = 'primary',
  size = 'md',
  type = 'button',
  pending = false,
  disabled = false,
  children,
  ...rest
}: ButtonProps) {
  return (
    <AstryxButton
      {...rest}
      type={type}
      label={children}
      variant={VARIANT[variant]}
      size={size}
      isLoading={pending}
      isDisabled={disabled}
    />
  );
}

export function LinkButton({
  variant = 'primary',
  size = 'md',
  to,
  children,
  className,
}: ButtonStyle & { to: string; children: string; className?: string }) {
  return (
    <AstryxButton
      href={to}
      label={children}
      variant={VARIANT[variant]}
      size={size}
      className={className}
    />
  );
}
