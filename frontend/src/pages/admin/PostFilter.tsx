import { CheckboxInput } from '@astryxdesign/core/CheckboxInput';
import { useState } from 'react';
import { AdminFilter } from '../../components/AdminFilter';
import { Chips } from '../../components/Chips';
import { Input } from '../../components/Input';
import type { FilterOption } from '../../lib/filterOptions';

type FilterValues = { keyword: string; status: string; blinded: string };

export function PostFilter({
  label,
  blindedLabel,
  statusOptions,
  initial,
  onSearch,
}: {
  label: string;
  blindedLabel: string;
  statusOptions: readonly FilterOption[];
  initial: FilterValues;
  onSearch: (values: FilterValues) => void;
}) {
  const [keyword, setKeyword] = useState(initial.keyword);
  return (
    <AdminFilter
      label={label}
      onSubmit={() => onSearch({ ...initial, keyword })}
      quick={
        <>
          <Chips
            label="상태"
            options={statusOptions}
            value={initial.status}
            onChange={(status) => onSearch({ ...initial, keyword, status })}
          />
          <CheckboxInput
            label={blindedLabel}
            htmlName="blinded"
            value={initial.blinded === 'true'}
            onChange={(checked) =>
              onSearch({ ...initial, keyword, blinded: checked ? 'true' : '' })
            }
          />
        </>
      }
    >
      <Input
        label="검색어"
        name="keyword"
        size="medium"
        placeholder="제목"
        value={keyword}
        onChange={(event) => setKeyword(event.target.value)}
      />
    </AdminFilter>
  );
}
