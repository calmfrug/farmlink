import { CommandPalette, CommandPaletteInput } from '@astryxdesign/core/CommandPalette';
import { createStaticSource } from '@astryxdesign/core/Typeahead';
import { useMemo } from 'react';
import { useNavigate } from 'react-router-dom';
import type { PendingCounts } from '../api/hooks/useAdminPending';
import { ADMIN_MENU, pendingOf } from './adminMenu';

const SCREENS = ADMIN_MENU.flatMap(({ items }) => items);

export function ScreenJump({
  isOpen,
  counts,
  onOpenChange,
}: {
  isOpen: boolean;
  counts: PendingCounts | undefined;
  onOpenChange: (isOpen: boolean) => void;
}) {
  const navigate = useNavigate();
  const source = useMemo(
    () =>
      createStaticSource(
        SCREENS.map((item) => ({
          id: item.to,
          label: item.label,
          auxiliaryData: pendingOf(item, counts),
        })),
      ),
    [counts],
  );
  return (
    <CommandPalette
      isOpen={isOpen}
      onOpenChange={onOpenChange}
      label="화면 이동"
      maxHeight="min(40rem, calc(100dvh - 2rem))"
      width="min(32rem, calc(100vw - 2rem))"
      searchSource={source}
      input={<CommandPaletteInput label="화면 이름" placeholder="화면 이름" />}
      emptySearchText="그런 화면이 없어요."
      renderItem={(item) => (
        <span className="jump-item">
          {item.label}
          {item.auxiliaryData > 0 && <small>{`처리할 일 ${item.auxiliaryData}건`}</small>}
        </span>
      )}
      onValueChange={(to) => void navigate(to)}
    />
  );
}
