import type { ComponentPropsWithRef } from 'react';
import { Link } from 'react-router-dom';

export function RouterLink({ href, ...rest }: ComponentPropsWithRef<'a'>) {
  return href === undefined ? <a {...rest} /> : <Link to={href} {...rest} />;
}
