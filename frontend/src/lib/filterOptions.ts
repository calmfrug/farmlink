export type FilterOption = { value: string; label: string };

export function filterOptions(
  labels: Readonly<Record<string, { label: string } | string>>,
): FilterOption[] {
  return [
    { value: '', label: '전체' },
    ...Object.entries(labels).map(([value, label]) => ({
      value,
      label: typeof label === 'string' ? label : label.label,
    })),
  ];
}
