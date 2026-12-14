import {
  AttachmentInputContainer,
  AttachmentInputHiddenInput,
  AttachmentInputItem,
  AttachmentInputItemGroup,
  AttachmentInputItemImage,
  AttachmentInputItemRemoveButton,
  AttachmentInputItemThumbnail,
  AttachmentInputRoot,
  AttachmentInputTrigger,
} from '../../seed-design/ui/attachment-input';
import { LIMITS } from '../lib/limits';
import { Field } from './Field';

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
  const entries = items.map((item) => ({
    id: item.key,
    file: item.file ?? new File([], item.name),
    status: item.error === null ? ('success' as const) : ('error' as const),
  }));
  return (
    <Field label={label} mark={mark}>
      {(control) => (
        <AttachmentInputRoot
          accept="image"
          maxFiles={LIMITS.FILE_MAX_COUNT}
          disabled={disabled}
          name="photos"
          acceptedFileEntries={entries}
          onAcceptedFileEntriesChange={() => {}}
          onFileAccept={(accepted) => onPick(accepted.map((entry) => entry.file))}
          onFileReject={(rejections) => onPick(rejections.map((rejection) => rejection.file))}
        >
          <AttachmentInputContainer>
            <AttachmentInputTrigger aria-label="파일 선택" />
            <AttachmentInputItemGroup aria-label={listLabel}>
              {entries.map((entry, index) => {
                const item = items[index];
                if (item === undefined) {
                  return null;
                }
                return (
                  <AttachmentInputItem key={entry.id} fileEntry={entry}>
                    <AttachmentInputItemThumbnail>
                      {item.src === undefined ? (
                        <AttachmentInputItemImage alt={item.name} />
                      ) : (
                        <img src={item.src} alt={item.name} />
                      )}
                    </AttachmentInputItemThumbnail>
                    <AttachmentInputItemRemoveButton
                      aria-label={`${item.name} 삭제`}
                      disabled={disabled}
                      onClick={() => onRemove(item.key)}
                    />
                    <span className="break-all text-xs text-fg-neutral">{item.name}</span>
                    {item.error !== null && (
                      <p className="text-xs text-fg-critical">{item.error}</p>
                    )}
                  </AttachmentInputItem>
                );
              })}
            </AttachmentInputItemGroup>
          </AttachmentInputContainer>
          <AttachmentInputHiddenInput id={control.id} />
        </AttachmentInputRoot>
      )}
    </Field>
  );
}
