import { HStack } from '@astryxdesign/core/Layout';
import { Text } from '@astryxdesign/core/Text';
import type { CodeFilter } from '../api/hooks/useCodes';
import { Button } from './Button';
import { Select } from './Select';

export function CodeFilterSelect({
  label,
  name,
  filter,
  value,
  onChange,
}: {
  label: string;
  name: string;
  filter: CodeFilter;
  value: string;
  onChange: (value: string) => void;
}) {
  return (
    <Select
      label={label}
      name={name}
      size="medium"
      disabled={filter.options === null}
      value={value}
      onChange={(event) => onChange(event.target.value)}
    >
      <option value="">전체</option>
      {filter.options === null && value !== '' && <option value={value}>적용된 조건</option>}
      {filter.options?.map((option) => (
        <option key={option.code} value={option.code}>
          {option.codeName}
        </option>
      ))}
    </Select>
  );
}

type FilterState = {
  label: string;
  filter: CodeFilter;
  appliedCount: number;
  onClear: () => void;
};

export function CodeFilterError({ filters }: { filters: readonly FilterState[] }) {
  const failed = filters.filter(({ filter }) => filter.options === null && !filter.isLoading);
  if (failed.length === 0) {
    return null;
  }
  return (
    <HStack gap={2} align="center" wrap="wrap">
      <Text role="status" size="sm" color="secondary">
        {`${failed.map(({ label }) => label).join(', ')} 목록을 불러오지 못해 지금은 고를 수 없어요.`}
      </Text>
      <Button
        variant="ghost"
        size="sm"
        pending={failed.some(({ filter }) => filter.retrying)}
        onClick={() => failed.forEach(({ filter }) => filter.retry())}
      >
        다시 시도
      </Button>
      {failed
        .filter(({ appliedCount }) => appliedCount > 0)
        .map(({ label, appliedCount, onClear }) => (
          <Button key={label} variant="secondary" size="sm" onClick={onClear}>
            {`${label} 조건 ${appliedCount}개 지우기`}
          </Button>
        ))}
    </HStack>
  );
}
