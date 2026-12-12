import { useContext } from 'react';
import { AuthContext, type Auth } from './AuthContext';

export function useAuth(): Auth {
  const auth = useContext(AuthContext);
  if (auth === null) {
    throw new Error('useAuth는 AuthProvider 안에서만 쓴다.');
  }
  return auth;
}
