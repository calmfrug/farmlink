import { FileInput } from '@astryxdesign/core/FileInput';
import { List, ListItem } from '@astryxdesign/core/List';

import { VStack } from '@astryxdesign/core/Stack';
import { Thumbnail } from '@astryxdesign/core/Thumbnail';
import { LIMITS } from '../lib/limits';
import { Button } from './Button';
import { fieldLabel } from './Field';

export type AttachmentItem = {
  key: string;
  name: string;
  error: string | null;
  file?: File;
  src?: string;
};

type AttachmentFieldProps = {
  label: string;
  listLabel: string;
  items: readonly AttachmentItem[];
  onPick: (files: File[]) => void;
  onRemove: (key: string) => void;
  disabled?: boolean;
  mark?: 'required' | 'optional';
};

export function AttachmentField({
  label,
  listLabel,
  items,
  onPick,
  onRemove,
  disabled = false,
  mark,
}: AttachmentFieldProps) {
  return (
    <VStack gap={2}>
      <FileInput
        label={fieldLabel(label, mark)}
        isMultiple
        value={[]}
        placeholder={`파일 선택 ${items.length}/${LIMITS.FILE_MAX_COUNT}`}
        isRequired={mark === 'required'}
        isDisabled={disabled}
        onChange={(files) => onPick(Array.isArray(files) ? files : files === null ? [] : [files])}
      />
      {items.length > 0 && (
        <List header={listLabel}>
          {items.map((item) => (
            <ListItem
              key={item.key}
              label={item.name}
              description={item.error ?? undefined}
              startContent={
                item.src === undefined ? undefined : <Thumbnail src={item.src} alt={item.name} />
              }
              endContent={
                <Button
                  variant="ghost"
                  size="sm"
                  aria-label={`${item.name} 삭제`}
                  disabled={disabled}
                  onClick={() => onRemove(item.key)}
                >
                  삭제
                </Button>
              }
            />
          ))}
        </List>
      )}
    </VStack>
  );
}
