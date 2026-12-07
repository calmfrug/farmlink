import { render, screen } from '@testing-library/react';
import App from './App';

describe('App', () => {
  it('루트 컴포넌트가 렌더된다', () => {
    render(<App />);
    expect(screen.getByRole('heading', { name: 'farmlink' })).toBeInTheDocument();
  });
});
