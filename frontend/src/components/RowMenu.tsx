import { MenuContent, MenuItem, MenuRoot, MenuTrigger } from '../../seed-design/ui/menu';
import { Button } from './Button';

export type RowMenuItem = { label: string; critical?: boolean; onSelect: () => void };

export function RowMenu({ items }: { items: RowMenuItem[] }) {
  if (items.length === 0) {
    return null;
  }
  return (
    <MenuRoot>
      <MenuTrigger asChild>
        <Button variant="secondary" size="sm">
          더보기
        </Button>
      </MenuTrigger>
      <MenuContent>
        {items.map((item) => (
          <MenuItem
            key={item.label}
            label={item.label}
            tone={item.critical === true ? 'critical' : 'neutral'}
            onClick={item.onSelect}
          />
        ))}
      </MenuContent>
    </MenuRoot>
  );
}
