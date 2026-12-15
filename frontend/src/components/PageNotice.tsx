import { Banner } from '@astryxdesign/core/Banner';

export function PageNotice({ tone, message }: { tone: 'positive' | 'neutral'; message: string }) {
  return <Banner status={tone === 'positive' ? 'success' : 'info'} title={message} />;
}
