import { Center } from '@astryxdesign/core/Center';
import { VStack } from '@astryxdesign/core/Layout';
import { EmptyState } from '@astryxdesign/core/EmptyState';
import { usePageTitle } from '../lib/pageTitle';
import { LinkButton } from './Button';

type StatusPageProps = { title: string; link: { to: string; label: string } };

export function StatusPage({ title, link }: StatusPageProps) {
  usePageTitle(title);
  return (
    <Center>
      <VStack paddingBlock={10}>
        <EmptyState
          title={title}
          headingLevel={1}
          actions={<LinkButton to={link.to}>{link.label}</LinkButton>}
        />
      </VStack>
    </Center>
  );
}
