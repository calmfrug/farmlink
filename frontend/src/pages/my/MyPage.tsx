import { useState } from 'react';
import { useAuth } from '../../auth/useAuth';
import { ButtonLink } from '../../components/ButtonLink';
import { Card } from '../../components/Card';
import { Columns } from '../../components/Columns';
import { Page } from '../../components/Page';
import { PageHeader } from '../../components/PageHeader';
import { useLeaveGuard } from '../../lib/useLeaveGuard';
import { GradeSection } from './GradeSection';
import { PasswordForm } from './PasswordForm';
import { ProfileForm } from './ProfileForm';
import { PushSection } from './PushSection';
import { WithdrawSection } from './WithdrawSection';

export function MyPage() {
  const auth = useAuth();
  const [profileDirty, setProfileDirty] = useState(false);
  const [passwordDirty, setPasswordDirty] = useState(false);
  const leaveGuard = useLeaveGuard(profileDirty || passwordDirty, 'edit');
  if (auth.status !== 'member') {
    return null;
  }
  const { me } = auth;
  const forms = (
    <>
      <Card title="내 정보">
        <ProfileForm me={me} onDirtyChange={setProfileDirty} />
      </Card>
      <Card title="비밀번호 변경">
        <PasswordForm onDirtyChange={setPasswordDirty} />
      </Card>
    </>
  );
  return (
    <Page width={me.memberType === 'USER' ? 'wide' : 'slim'}>
      <PageHeader title="내 정보" />
      {me.memberType === 'USER' ? (
        <Columns
          side={
            <>
              <Card label="등급">
                <GradeSection me={me} />
              </Card>
              <Card title="알림 설정">
                <PushSection />
              </Card>
              <ButtonLink to={`/members/${me.id}`} variant="secondary">
                내 프로필 보기
              </ButtonLink>
              <WithdrawSection />
            </>
          }
        >
          {forms}
        </Columns>
      ) : (
        forms
      )}
      {leaveGuard}
    </Page>
  );
}
