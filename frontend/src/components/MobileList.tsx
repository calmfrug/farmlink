import { HStack, VStack } from '@astryxdesign/core/Layout';
import { List, ListItem } from '@astryxdesign/core/List';
import { Text } from '@astryxdesign/core/Text';
import { Fragment, type ReactNode } from 'react';

type MaybeNode = ReactNode | null | undefined | false;

type NodeInput = MaybeNode | readonly MaybeNode[] | null | undefined;

function present(nodes: NodeInput): ReactNode[] {
  if (nodes === null || nodes === undefined || nodes === false) {
    return [];
  }
  const list: readonly MaybeNode[] = Array.isArray(nodes) ? nodes : [nodes];
  return list.filter(
    (node): node is ReactNode => node !== null && node !== undefined && node !== false,
  );
}

export function MobileDetail({ children }: { children: ReactNode }) {
  return (
    <Text type="body" size="sm" color="secondary">
      {children}
    </Text>
  );
}

export function MobileList({ label, children }: { label: string; children: ReactNode }) {
  return (
    <List aria-label={label} hasDividers edge="flush">
      {children}
    </List>
  );
}

export function MobileListItem({
  title,
  status,
  amount,
  details = [],
  actions = [],
  children,
}: {
  title: ReactNode;
  status?: ReactNode;
  amount?: ReactNode;
  details?: NodeInput;
  actions?: NodeInput;
  children?: ReactNode;
}) {
  const detailNodes = present(details);
  const actionNodes = present(actions);
  return (
    <ListItem
      label={
        <VStack gap={2} paddingBlock={2}>
          <HStack gap={2} align="center" wrap="wrap">
            {title}
            {status}
          </HStack>
          {amount !== null && amount !== undefined && amount !== false && (
            <Text size="lg" weight="bold" color="accent" hasTabularNumbers>
              {amount}
            </Text>
          )}
          {detailNodes.length > 0 && (
            <HStack gap={2} align="center" wrap="wrap">
              {detailNodes.map((detail, index) =>
                typeof detail === 'string' || typeof detail === 'number' ? (
                  <MobileDetail key={index}>{detail}</MobileDetail>
                ) : (
                  <Fragment key={index}>{detail}</Fragment>
                ),
              )}
            </HStack>
          )}
          {actionNodes.length > 0 && (
            <HStack gap={2} align="center" wrap="wrap">
              {actionNodes.map((action, index) => (
                <Fragment key={index}>{action}</Fragment>
              ))}
            </HStack>
          )}
          {children}
        </VStack>
      }
    />
  );
}
