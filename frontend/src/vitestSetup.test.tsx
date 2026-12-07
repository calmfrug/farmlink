import { render, screen } from '@testing-library/react';
import { useState } from 'react';
import { afterEach, describe, expect, it, vi } from 'vitest';

function Counter() {
  const [count, setCount] = useState(0);
  return <button onClick={() => setCount(count + 1)}>{count}</button>;
}

describe('vitest.setup', () => {
  afterEach(() => {
    vi.restoreAllMocks();
  });

  it('Given vitest.setup, When act 밖에서 상태를 갱신하면, Then act 경고가 난다', () => {
    const consoleError = vi.spyOn(console, 'error').mockImplementation(() => {});
    render(<Counter />);

    // fireEvent는 act로 감싸므로 DOM의 click을 직접 부른다.
    screen.getByRole('button').click();

    expect(consoleError).toHaveBeenCalledWith(
      expect.stringContaining('not wrapped in act'),
      'Counter',
    );
  });
});
