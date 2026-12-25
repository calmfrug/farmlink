import { useId } from 'react';
import { Navigate } from 'react-router-dom';
import { VStack } from '@astryxdesign/core/Layout';
import { Text } from '@astryxdesign/core/Text';
import { useAuth } from '../../auth/useAuth';
import { PagePanel, Page } from '../../components/Page';
import { PageHeader } from '../../components/PageHeader';
import { homePath } from '../../routes/safeNext';
import { PasswordForm } from '../my/PasswordForm';

const INTRO =
  '임시 비밀번호나 처음 받은 비밀번호로 로그인했어요. 새 비밀번호로 바꿔야 다른 화면을 쓸 수 있어요.';

export function PasswordChangePage() {
  const titleId = useId();
  const auth = useAuth();
  if (auth.status === 'member' && auth.me.passwordChangeRequired !== true) {
    return <Navigate replace to={homePath(auth.me)} />;
  }
  return (
    <Page width="form">
      <VStack as="section" gap={6}>
        <PageHeader title="비밀번호 변경" titleId={titleId} />
        <PagePanel>
          <Text color="secondary">{INTRO}</Text>
          <PasswordForm />
        </PagePanel>
      </VStack>
    </Page>
  );
}
