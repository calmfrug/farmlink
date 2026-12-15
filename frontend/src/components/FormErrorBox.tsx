import { Banner } from '@astryxdesign/core/Banner';

export function FormErrorBox({ message }: { message: string }) {
  return <Banner status="error" title={message} role="alert" />;
}
