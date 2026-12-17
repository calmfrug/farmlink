import { Field as AstryxField } from '@astryxdesign/core/Field';
import { useMediaQuery } from '@astryxdesign/core/hooks';
import { HStack, VStack } from '@astryxdesign/core/Layout';
import { Text } from '@astryxdesign/core/Text';
import { useId, type ReactNode } from 'react';

type FieldProps = {
  label: string;
  error?: string | null;
  hint?: string;
  className?: string;
  mark?: 'required' | 'optional';
  count?: { current: number; max: number };
  describedBy?: string;
  children: (control: { id: string; 'aria-describedby': string | undefined }) => ReactNode;
};

const OPTIONAL_MARK = '(선택)';

function joinIds(...ids: (string | undefined)[]): string | undefined {
  const joined = ids.filter((id) => id !== undefined && id !== '').join(' ');
  return joined === '' ? undefined : joined;
}

export function fieldLabel(label: string, mark: 'required' | 'optional' | undefined): string {
  return mark === 'optional' ? `${label}${OPTIONAL_MARK}` : label;
}

export function FieldAction({ children }: { children: ReactNode }) {
  const isMobile = useMediaQuery('(max-width: 820px)');
  if (isMobile) {
    return <HStack gap={2}>{children}</HStack>;
  }
  return (
    <VStack gap={1}>
      <Text type="label" aria-hidden="true">
        {'\u00A0'}
      </Text>
      <HStack gap={2}>{children}</HStack>
    </VStack>
  );
}

export function Field({
  label,
  error,
  hint,
  className,
  mark,
  count,
  describedBy,
  children,
}: FieldProps) {
  const id = useId();
  const hintId = `${id}-hint`;
  const errorId = `${id}-error`;
  const invalid = error !== undefined && error !== null && error !== '';
  const hintShown = hint !== undefined && hint !== '' && !invalid;
  return (
    <AstryxField
      label={fieldLabel(label, mark)}
      inputID={id}
      isRequired={mark === 'required'}
      description={hintShown ? hint : undefined}
      descriptionID={hintId}
      status={invalid ? { type: 'error', message: error, messageID: errorId } : undefined}
      className={className}
    >
      {children({
        id,
        'aria-describedby': joinIds(
          describedBy,
          hintShown ? hintId : undefined,
          invalid ? errorId : undefined,
        ),
      })}
      {count !== undefined && (
        <Text type="body" size="sm" color="secondary">
          {`${count.current}/${count.max}`}
        </Text>
      )}
    </AstryxField>
  );
}
