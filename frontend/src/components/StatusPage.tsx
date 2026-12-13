import { Link } from 'react-router-dom';
import { ResultSection } from '../../seed-design/ui/result-section';

type StatusPageProps = { title: string; link: { to: string; label: string } };

export function StatusPage({ title, link }: StatusPageProps) {
  return (
    <ResultSection
      size="large"
      title={title}
      titleAs="h1"
      primaryActionProps={{ asChild: true, children: <Link to={link.to}>{link.label}</Link> }}
    />
  );
}
