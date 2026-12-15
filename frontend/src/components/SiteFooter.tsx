import { Divider } from '@astryxdesign/core/Divider';
import { HStack, VStack } from '@astryxdesign/core/Layout';
import { Link } from '@astryxdesign/core/Link';
import { Text } from '@astryxdesign/core/Text';
import { useAuth } from '../auth/useAuth';

type FooterLink = { to: string; label: string };
type FooterGroup = { title: string; links: readonly FooterLink[] };

const FIND_WORK: FooterGroup = {
  title: '작업자',
  links: [
    { to: '/jobs', label: '공고 목록' },
    { to: '/my/applications', label: '내 지원' },
  ],
};
const FIND_WORKERS: FooterGroup = {
  title: '구인자',
  links: [
    { to: '/seekers', label: '구직 글 목록' },
    { to: '/my/jobs', label: '내 공고' },
  ],
};
const ACCOUNT: FooterGroup = {
  title: '계정',
  links: [
    { to: '/my/settlements', label: '정산' },
    { to: '/my/notifications', label: '알림' },
  ],
};

function useGroups(): readonly FooterGroup[] {
  const auth = useAuth();
  if (auth.status !== 'member') {
    return [FIND_WORK, FIND_WORKERS];
  }
  return auth.me.memberType === 'ADMIN' ? [] : [FIND_WORK, FIND_WORKERS, ACCOUNT];
}

export function SiteFooter({ hasLinks = false }: { hasLinks?: boolean }) {
  const groups = useGroups();
  return (
    <VStack as="footer" role="contentinfo" gap={6} width="100%" paddingBlock={6}>
      <Divider />
      <HStack justify="between" align="start" wrap="wrap" gap={8}>
        <VStack gap={1}>
          <Text weight="bold" size="lg">
            farmlink
          </Text>
          <Text color="secondary">일손이 필요한 농가와 일하고 싶은 사람을 이어요.</Text>
        </VStack>
        {hasLinks && groups.length > 0 && (
          <HStack as="nav" aria-label="사이트 안내" align="start" wrap="wrap" gap={10}>
            {groups.map((group) => (
              <VStack key={group.title} gap={2}>
                <Text weight="semibold" size="sm">
                  {group.title}
                </Text>
                {group.links.map((link) => (
                  <Link key={link.to} href={link.to} color="secondary">
                    {link.label}
                  </Link>
                ))}
              </VStack>
            ))}
          </HStack>
        )}
      </HStack>
      <Divider />
      <HStack justify="between" wrap="wrap" gap={2}>
        <Text size="sm" color="secondary">
          farmlink는 포트폴리오용 데모 서비스예요.
        </Text>
        <Text size="sm" color="secondary" hasTabularNumbers>
          © {new Date().getFullYear()} farmlink
        </Text>
      </HStack>
    </VStack>
  );
}
