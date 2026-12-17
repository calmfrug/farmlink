import { Text } from '@astryxdesign/core/Text';
import { Token } from '@astryxdesign/core/Token';
import { gradeColor, gradeLabel } from '../lib/labels';

export function GradeToken({ code }: { code: string | null | undefined }) {
  if (code === null || code === undefined) {
    return <Text>-</Text>;
  }
  return <Token label={gradeLabel(code)} color={gradeColor(code)} size="sm" />;
}
