import { RadioList, RadioListItem } from '@astryxdesign/core/RadioList';

export type PayType = 'HOURLY' | 'DAILY';

export function PayTypeField({
  label,
  name,
  value,
  onChange,
  disabled = false,
}: {
  label: string;
  name: string;
  value: PayType;
  onChange: (value: PayType) => void;
  disabled?: boolean;
}) {
  return (
    <RadioList
      label={label}
      htmlName={name}
      value={value}
      isDisabled={disabled}
      orientation="horizontal"
      controlClassName="pay-type"
      onChange={(next: string) => onChange(next === 'HOURLY' ? 'HOURLY' : 'DAILY')}
    >
      <RadioListItem value="HOURLY" label="시급" />
      <RadioListItem value="DAILY" label="일당" />
    </RadioList>
  );
}
