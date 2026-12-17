import { useMediaQuery } from '@astryxdesign/core/hooks';
import { Heading } from '@astryxdesign/core/Text';

export function LandingHeading({ id, children }: { id: string; children: string }) {
  const isMobile = useMediaQuery('(max-width: 820px)');
  return (
    <Heading
      level={2}
      id={id}
      {...(isMobile ? {} : { type: 'display-3' })}
      weight="bold"
      textWrap="balance"
    >
      {children}
    </Heading>
  );
}
