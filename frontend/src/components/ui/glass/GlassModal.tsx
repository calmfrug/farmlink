import type { ReactNode } from 'react';

type GlassModalProps = {
  title: string;
  description?: string;
  children?: ReactNode;
  actions?: ReactNode;
  cancelLabel?: string;
  onClose: () => void;
};

export function GlassModal({ title }: GlassModalProps) {
  return <div>{title}</div>;
}
