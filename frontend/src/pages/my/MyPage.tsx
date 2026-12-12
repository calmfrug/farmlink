import { useId, type ReactNode } from 'react';
import { useAuth } from '../../auth/useAuth';
import { GradeSection } from './GradeSection';
import { PasswordForm } from './PasswordForm';
import { ProfileForm } from './ProfileForm';
import { WithdrawSection } from './WithdrawSection';

function MySection({ title, children }: { title: string; children: ReactNode }) {
  const titleId = useId();
  return (
    <section aria-labelledby={titleId} className="rounded-3xl bg-surface p-6">
      <h2 id={titleId} className="text-xl font-bold tracking-tight text-text">
        {title}
      </h2>
      <div className="mt-6">{children}</div>
    </section>
  );
}

export function MyPage() {
  const auth = useAuth();
  if (auth.status !== 'member') {
    return null;
  }
  const { me } = auth;
  return (
    <div className="mx-auto flex max-w-3xl flex-col gap-6 pb-6 pt-10">
      <h1 className="text-2xl font-bold tracking-tight text-text">마이페이지</h1>
      <MySection title="내 정보">
        <ProfileForm me={me} />
      </MySection>
      <MySection title="비밀번호 변경">
        <PasswordForm />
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
  );
}
