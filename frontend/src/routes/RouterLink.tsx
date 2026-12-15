import type { ComponentPropsWithRef } from 'react';
import { Link } from 'react-router-dom';

export function RouterLink({ href = '', ...rest }: ComponentPropsWithRef<'a'>) {
  return <Link to={href} {...rest} />;
}
