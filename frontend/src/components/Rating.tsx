import { VisuallyHidden } from '@astryxdesign/core/VisuallyHidden';
import { Star } from 'lucide-react';
import { formatRating } from '../lib/format';

export function Rating({ value }: { value: number }) {
  return (
    <span className="rating">
      <Star size={16} aria-hidden="true" />
      <VisuallyHidden>평점 </VisuallyHidden>
      {formatRating(value)}
    </span>
  );
}
