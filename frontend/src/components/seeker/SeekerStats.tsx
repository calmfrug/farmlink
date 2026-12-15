import { HStack } from '@astryxdesign/core/HStack';
import { Link } from '@astryxdesign/core/Link';
import { Text } from '@astryxdesign/core/Text';
import { VStack } from '@astryxdesign/core/VStack';
import type { SeekerPostSummary } from '../../api/hooks/useSeekerPosts';
import { formatRating } from '../../lib/format';
import { gradeBadge } from '../../lib/labels';
import { Badge } from '../Badge';

export function SeekerStats({
  seeker,
  nameTo,
}: {
  seeker: SeekerPostSummary['seeker'];
  nameTo?: string;
}) {
  const name =
    nameTo !== undefined ? (
      <Link href={nameTo} weight="bold">
        {seeker.name}
      </Link>
    ) : (
      <Text>{seeker.name}</Text>
    );
  return (
    <VStack gap={1}>
      <HStack gap={2} vAlign="center" wrap="wrap">
        {name}
        <Badge {...gradeBadge(seeker.gradeCode)} />
      </HStack>
      <Text color="secondary">{`평점 ${formatRating(seeker.avgRating)} · 완료 ${seeker.completedCount} · 노쇼 ${seeker.noShowCount90d}`}</Text>
    </VStack>
  );
}
