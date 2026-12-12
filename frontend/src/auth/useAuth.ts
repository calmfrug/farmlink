import { useContext } from 'react';
import { useLogin, useLogout } from '../api/hooks/useAuthMutations';
import { AuthContext, type Auth } from './AuthContext';

export type AuthApi = Auth & {
  login: ReturnType<typeof useLogin>;
  logout: ReturnType<typeof useLogout>;
};

export function useAuth(): AuthApi {
  const auth = useContext(AuthContext);
  const login = useLogin();
  const logout = useLogout();
  if (auth === null) {
    throw new Error('useAuth는 AuthProvider 안에서만 쓴다.');
  }
  return { ...auth, login, logout };
}
