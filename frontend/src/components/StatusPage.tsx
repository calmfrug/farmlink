import { Link } from 'react-router-dom';
import { LINK, SURFACE_PANEL } from './styles';

type StatusPageProps = { title: string; link: { to: string; label: string } };

export function StatusPage({ title, link }: StatusPageProps) {
  return (
    <section className={SURFACE_PANEL}>
      <h1 className="text-xl font-bold tracking-tight text-text">{title}</h1>
      <Link to={link.to} className={`mt-4 inline-block ${LINK}`}>
        {link.label}
      </Link>
    </section>
  );
}
