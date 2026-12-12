import { Link } from 'react-router-dom';
import { LINK, SURFACE_PANEL } from './styles';

type EmptyStateProps = {
  message: string;
  link?: { to: string; label: string; onClick?: () => void };
};

export function EmptyState({ message, link }: EmptyStateProps) {
  return (
    <div className={SURFACE_PANEL}>
      <p>{message}</p>
      {link && (
        <Link to={link.to} onClick={link.onClick} className={`mt-4 inline-block ${LINK}`}>
          {link.label}
        </Link>
      )}
    </div>
  );
}
