import { Navigate } from 'react-router-dom';
import { useAuth } from '../../auth/useAuth';
import { AccountCard } from '../../components/AccountCard';
import { homePath } from '../../routes/safeNext';
import { PasswordForm } from '../my/PasswordForm';

const INTRO =
  '임시 비밀번호나 처음 받은 비밀번호로 로그인했어요. 새 비밀번호로 바꿔야 다른 화면을 쓸 수 있어요.';

export function PasswordChangePage() {
  const auth = useAuth();
  if (auth.status === 'member' && auth.me.passwordChangeRequired !== true) {
    return <Navigate replace to={homePath(auth.me)} />;
  }
  return (
    <AccountCard title="비밀번호 변경">
      <p>{INTRO}</p>
      <PasswordForm isOnlyForm />
    </AccountCard>
  );
}
