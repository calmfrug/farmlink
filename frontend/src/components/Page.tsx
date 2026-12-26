import { Card } from '@astryxdesign/core/Card';
import { Center } from '@astryxdesign/core/Center';
import { VStack } from '@astryxdesign/core/Layout';
import { Heading } from '@astryxdesign/core/Text';
import type { ReactNode } from 'react';

const WIDTH = { wide: '72rem', form: 640, slim: '44rem' } as const;

export function Page({
  width = 'wide',
  children,
}: {
  width?: keyof typeof WIDTH;
  children: ReactNode;
}) {
  const column = (
    <VStack gap={6} width="100%" maxWidth={WIDTH[width]} paddingBlock={6}>
      {children}
    </VStack>
  );
  return width === 'slim' ? column : <Center axis="horizontal">{column}</Center>;
}

export function PagePanel({
  title,
  label,
  isAccent = false,
  children,
}: {
  title?: string;
  label?: string;
  isAccent?: boolean;
  children: ReactNode;
}) {
  const name = label ?? title;
  return (
    <Card
      {...(name === undefined ? {} : { role: 'region', 'aria-label': name })}
      padding={6}
      variant={isAccent ? 'green' : 'default'}
    >
      <VStack gap={4}>
        {title !== undefined && (
          <Heading level={3} accessibilityLevel={2}>
            {title}
          </Heading>
        )}
        {children}
      </VStack>
    </Card>
  );
}
