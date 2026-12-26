import { Notice } from './Notice';

export function FormErrorBox({ message }: { message: string }) {
  return (
    <Notice tone="danger" role="alert">
      {message}
    </Notice>
  );
}
