import { HStack, VStack } from '@astryxdesign/core/Layout';
import { Heading, Text } from '@astryxdesign/core/Text';
import type { ReactNode } from 'react';
import { usePageTitle } from '../lib/pageTitle';

type PageHeaderProps = {
  title: string;
  titleId?: string;
  badge?: ReactNode;
  badgeAbove?: boolean;
  description?: string;
  action?: ReactNode;
};

export function PageHeader({
  title,
  titleId,
  badge,
  badgeAbove = false,
  description,
  action,
}: PageHeaderProps) {
  usePageTitle(title);
  const heading = (
    <Heading level={1} id={titleId} className="page-title">
      {title}
    </Heading>
  );
  return (
    <HStack justify="between" align="end" wrap="wrap" gap={4}>
      <VStack gap={1} hAlign="start">
        {badgeAbove ? (
          <VStack gap={2} hAlign="start">
            {badge}
            {heading}
          </VStack>
        ) : (
          <HStack gap={3} align="center" wrap="wrap">
            {heading}
            {badge}
          </HStack>
        )}
        {description !== undefined && (
          <Text type="body" color="secondary">
            {description}
          </Text>
        )}
      </VStack>
      {action}
    </HStack>
  );
}
