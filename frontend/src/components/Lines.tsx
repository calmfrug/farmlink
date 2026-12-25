import { VStack } from '@astryxdesign/core/VStack';
import { Text } from '@astryxdesign/core/Text';
import type { ComponentProps } from 'react';

type LinesProps = { text: string } & Pick<
  ComponentProps<typeof Text>,
  'color' | 'size' | 'type' | 'weight'
>;

export function Lines({ text, ...style }: LinesProps) {
  return (
    <VStack gap={1}>
      {text.split('\n').map((line, index) => (
        <Text key={index} as="p" {...style}>
          {line}
        </Text>
      ))}
    </VStack>
  );
}
