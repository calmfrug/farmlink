import { Text } from '@astryxdesign/core/Text';
import { gradeLabel } from '../lib/labels';

export function GradeToken({ code }: { code: string | null | undefined }) {
  if (code === null || code === undefined) {
    return <Text>-</Text>;
  }
  return <span className="grade-token">{gradeLabel(code)}</span>;
}
