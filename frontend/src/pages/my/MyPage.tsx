import { useState } from 'react';
import { useAuth } from '../../auth/useAuth';
import { Page, PagePanel } from '../../components/Page';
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
  return (
    <Page width="form">
      <PageHeader title="마이페이지" />
      <PagePanel title="내 정보">
        <ProfileForm me={me} onDirtyChange={setProfileDirty} />
      </PagePanel>
      <PagePanel title="비밀번호 변경">
        <PasswordForm onDirtyChange={setPasswordDirty} />
      </PagePanel>
      {me.memberType === 'USER' && (
        <>
          <PagePanel title="등급">
            <GradeSection me={me} />
          </PagePanel>
          <PagePanel title="알림 설정">
            <PushSection />
          </PagePanel>
          <PagePanel title="탈퇴">
            <WithdrawSection />
          </PagePanel>
        </>
      )}
      {leaveGuard}
    </Page>
  );
}
