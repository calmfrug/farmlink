import { useCodes, type CodeGroup, type CodeOption } from '../api/hooks/useCodes';
import { VStack } from '@astryxdesign/core/Stack';
import { AreaError } from './AreaError';
import { Select } from './Select';

type CodeSelectFieldProps = {
  label: string;
  name: string;
  group: CodeGroup;
  value: string;
  onChange: (value: string) => void;
  onBlur: () => void;
  error?: string;
  disabled?: boolean;
  current?: CodeOption;
  emptyLabel?: string;
  mark?: 'required' | 'optional';
};

export function CodeSelectField({
  label,
  name,
  group,
  value,
  onChange,
  onBlur,
  error,
  disabled = false,
  current,
  emptyLabel = '선택하세요',
  mark,
}: CodeSelectFieldProps) {
  const codes = useCodes(group);
  const inactive =
    current !== undefined &&
    codes.data !== undefined &&
    !codes.data.some((option) => option.code === current.code)
      ? current
      : null;
  return (
    <VStack gap={4}>
      <Select
        label={label}
        mark={mark}
        name={name}
        disabled={disabled}
        value={value}
        onChange={(event) => onChange(event.target.value)}
        onBlur={onBlur}
        error={error}
      >
        <option value="">{emptyLabel}</option>
        {codes.data?.map((option) => (
          <option key={option.code} value={option.code}>
            {option.codeName}
          </option>
        ))}
        {inactive !== null && <option value={inactive.code}>{inactive.codeName}</option>}
      </Select>
      {codes.isLoadingError && (
        <AreaError error={codes.error} onRetry={() => void codes.refetch()} />
      )}
    </VStack>
  );
}
