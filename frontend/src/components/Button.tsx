import {
  Button as AstryxButton,
  type ButtonProps as AstryxButtonProps,
} from '@astryxdesign/core/Button';

type ButtonVariant = 'primary' | 'secondary' | 'danger' | 'ghost';

type ButtonProps = Omit<
  AstryxButtonProps,
  'label' | 'variant' | 'size' | 'isDisabled' | 'isLoading' | 'children' | 'href' | 'as'
> & {
  variant?: ButtonVariant;
  size?: AstryxButtonProps['size'];
  children: string;
  pending?: boolean;
  disabled?: boolean;
};

const VARIANT = {
  primary: 'primary',
  secondary: 'secondary',
  danger: 'destructive',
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
