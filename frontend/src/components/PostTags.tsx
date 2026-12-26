import { BLINDED, isBlinded, type BadgeLabel } from '../lib/labels';
import { StatusTag } from './StatusTag';

export function PostTags({
  badge,
  post,
}: {
  badge: BadgeLabel | undefined;
  post: { status: string; blindedAt?: string | null };
}) {
  return (
    <span className="post-tags">
      {badge !== undefined && <StatusTag {...badge} />}
      {isBlinded(post) && <StatusTag {...BLINDED} />}
    </span>
  );
}
