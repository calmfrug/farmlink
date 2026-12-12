type Option<T extends string> = { value: T; label: string };

type GlassSegmentedProps<T extends string> = {
  label: string;
  options: readonly Option<T>[];
  value: T;
  onChange: (value: T) => void;
};

export function GlassSegmented<T extends string>({ label }: GlassSegmentedProps<T>) {
  return <div>{label}</div>;
}
