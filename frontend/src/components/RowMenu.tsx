import { MoreMenu } from '@astryxdesign/core/MoreMenu';

export type RowMenuItem = { label: string; critical?: boolean; onSelect: () => void };

export function RowMenu({ items, size = 'sm' }: { items: RowMenuItem[]; size?: 'sm' | 'md' }) {
  if (items.length === 0) {
    return null;
  }
  return (
    <MoreMenu
      label="더보기"
      variant="secondary"
      size={size}
      alignment="end"
      items={items.map((item) => ({
        label: item.label,
        onClick: item.onSelect,
        ...(item.critical === true ? { variant: 'destructive' as const } : {}),
      }))}
    />
  );
}
