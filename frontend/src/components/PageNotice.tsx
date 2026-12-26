import { Notice } from './Notice';

export function PageNotice({ tone, message }: { tone: 'positive' | 'neutral'; message: string }) {
  return <Notice tone={tone === 'positive' ? 'success' : 'neutral'}>{message}</Notice>;
}
