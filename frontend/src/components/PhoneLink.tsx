import { Phone } from 'lucide-react';

export function PhoneLink({ phone, label = phone }: { phone: string; label?: string }) {
  return (
    <a className="button-link" href={`tel:${phone}`}>
      <Phone size={18} aria-hidden="true" />
      {label}
    </a>
  );
}
