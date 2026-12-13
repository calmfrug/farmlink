import { useId, useState, type ReactNode } from 'react';
import { useAuth } from '../../auth/useAuth';
import { PageHeader } from '../../components/PageHeader';
import { CARD, PAGE } from '../../components/styles';
import { useLeaveGuard } from '../../lib/useLeaveGuard';
import { GradeSection } from './GradeSection';
import { PasswordForm } from './PasswordForm';
import { ProfileForm } from './ProfileForm';
import { WithdrawSection } from './WithdrawSection';

function MySection({ title, children }: { title: string; children: ReactNode }) {
  const titleId = useId();
  return (
    <section aria-labelledby={titleId} className={`${CARD} gap-6`}>
      <h2 id={titleId} className="text-xl font-bold text-fg-neutral">
        {title}
      </h2>
      {children}
    </section>
  );
}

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
    <div className={PAGE}>
      <PageHeader title="마이페이지" />
      <div className="flex flex-col gap-10">
        <MySection title="내 정보">
          <ProfileForm me={me} onDirtyChange={setProfileDirty} />
        </MySection>
        <MySection title="비밀번호 변경">
          <PasswordForm onDirtyChange={setPasswordDirty} />
        </MySection>
        {me.memberType === 'USER' && (
          <>
            <MySection title="등급">
              <GradeSection me={me} />
            </MySection>
            <MySection title="탈퇴">
              <WithdrawSection />
            </MySection>
          </>
        )}
      </div>
      {leaveGuard}
    </div>
  );
}
