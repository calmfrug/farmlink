import { Card } from '@astryxdesign/core/Card';
import { HStack, VStack } from '@astryxdesign/core/Layout';
import { List, ListItem } from '@astryxdesign/core/List';
import { Text } from '@astryxdesign/core/Text';
import type { ReactNode } from 'react';
import type { JobQuestion } from '../../api/hooks/useJobQuestions';
import { EmptyState } from '../../components/EmptyState';
import { formatDateTime } from '../../lib/date';
import { Lines } from '../../components/Lines';

type JobQuestionListProps = {
  items: readonly JobQuestion[];
  renderActions?: (item: JobQuestion) => ReactNode;
};

function Answer({ item }: { item: JobQuestion }) {
  if (item.answer === null) {
    return <Text color="secondary">답변 대기</Text>;
  }
  return (
    <Card variant="muted" padding={3}>
      <VStack gap={1}>
        <Text weight="semibold">구인자 답변</Text>
        <Lines text={item.answer} />
        {item.answeredAt !== null && (
          <Text color="secondary" size="sm">
            {formatDateTime(item.answeredAt)}
          </Text>
        )}
      </VStack>
    </Card>
  );
}

export function JobQuestionList({ items, renderActions }: JobQuestionListProps) {
  if (items.length === 0) {
    return <EmptyState message="아직 문의가 없어요." />;
  }
  return (
    <List>
      {items.map((item) => (
        <ListItem
          key={item.id}
          label={
            <VStack gap={3}>
              <HStack gap={2} align="center">
                <Text weight="semibold">{item.asker.name}</Text>
                <Text color="secondary">{formatDateTime(item.createdAt)}</Text>
              </HStack>
              <Lines text={item.content} />
              <Answer item={item} />
              {renderActions?.(item)}
            </VStack>
          }
        />
      ))}
    </List>
  );
}
