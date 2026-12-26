import { Selector } from '@astryxdesign/core/Selector';
import { Children, Fragment, isValidElement, type ReactNode } from 'react';
import { fieldLabel } from './Field';

const SIZE = { small: 'sm', medium: 'md', large: 'lg' } as const;

type SelectOption = { value: string; label: string; disabled: boolean };

type SelectProps = {
  label: string;
  name?: string;
  value?: string;
  onChange?(this: void, event: { target: { value: string } }): void;
  onBlur?: () => void;
  error?: string | null;
  className?: string;
  mark?: 'required' | 'optional';
  size?: keyof typeof SIZE;
  labelHidden?: boolean;
  disabled?: boolean;
  'aria-describedby'?: string;
  children?: ReactNode;
};

function textOf(node: ReactNode): string {
  return Children.toArray(node)
    .map((child) => (typeof child === 'string' || typeof child === 'number' ? String(child) : ''))
    .join('');
}

function optionsOf(children: ReactNode): SelectOption[] {
  return Children.toArray(children).flatMap((child): SelectOption[] => {
    if (!isValidElement<{ children?: ReactNode; value?: string; disabled?: boolean }>(child)) {
      return [];
    }
    if (child.type === Fragment) {
      return optionsOf(child.props.children);
    }
    if (child.type !== 'option') {
      return [];
    }
    const text = textOf(child.props.children);
    return [
      { value: child.props.value ?? text, label: text, disabled: child.props.disabled === true },
    ];
  });
}

function isPressingOption(trigger: HTMLElement, next: EventTarget | null): boolean {
  return (
    trigger.getAttribute('aria-expanded') === 'true' &&
    (next === null || (next instanceof Node && next.contains(trigger)))
  );
}

export function Select({
  label,
  name,
  value,
  onChange,
  onBlur,
  error,
  className,
  mark,
  size = 'large',
  labelHidden = false,
  disabled,
  'aria-describedby': describedBy,
  children,
}: SelectProps) {
  const invalid = error !== undefined && error !== null && error !== '';
  return (
    <Selector
      label={fieldLabel(label, mark)}
      isLabelHidden={labelHidden}
      htmlName={name}
      options={optionsOf(children)}
      value={value}
      onChange={(next) => onChange?.({ target: { value: next } })}
      ref={(trigger) => {
        if (trigger === null) {
          return undefined;
        }
        if (name !== undefined) {
          trigger.name = name;
        }
        if (onBlur === undefined) {
          return undefined;
        }
        const leave = (event: FocusEvent) => {
          if (!isPressingOption(trigger, event.relatedTarget)) {
            onBlur();
          }
        };
        trigger.addEventListener('blur', leave);
        return () => trigger.removeEventListener('blur', leave);
      }}
      size={SIZE[size]}
      isRequired={mark === 'required'}
      isDisabled={disabled}
      status={invalid ? { type: 'error', message: error } : undefined}
      containerClassName={className}
      aria-describedby={describedBy}
    />
  );
}
