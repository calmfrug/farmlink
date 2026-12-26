import { render, screen, within } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import type { JobQuestion } from '../../api/hooks/useJobQuestions';
import { JobQuestionList } from './JobQuestionList';

const WAITING: JobQuestion = {
  jobPostId: 7,
  id: 7,
  asker: { id: 2, name: '이일꾼' },
  content: '주차할 곳이 있나요?',
  createdAt: '2099-12-02T10:30:00+09:00',
  answer: null,
  answeredAt: null,
  deletable: false,
};

const ANSWERED: JobQuestion = {
  ...WAITING,
  id: 8,
  asker: { id: 3, name: '박작업' },
  content: '점심은 주시나요?',
  answer: '도시락을 드립니다.',
  answeredAt: '2099-12-03T08:15:00+09:00',
};

describe('JobQuestionList', () => {
  it('[JOB-06] Given JobQuestionItem 목록, When 렌더, Then 행에 asker.name, createdAt, content가 보이고 answer가 없으면 "답변 대기"다', () => {
    render(<JobQuestionList items={[WAITING]} />);

    const row = within(screen.getByRole('listitem'));
    expect(row.getByText('이일꾼')).toBeVisible();
    expect(row.getByText('2099-12-02 10:30')).toBeVisible();
    expect(row.getByText('주차할 곳이 있나요?')).toBeVisible();
    expect(row.getByText('답변 대기')).toBeVisible();
    expect(row.queryByText('구인자 답변')).not.toBeInTheDocument();
  });

  it('[JOB-07] Given answer가 있는 문의, When 렌더, Then "구인자 답변" 아래에 answer와 answeredAt이 보인다', () => {
    render(<JobQuestionList items={[ANSWERED]} />);

    const row = within(screen.getByRole('listitem'));
    expect(row.getByText('구인자 답변')).toBeVisible();
    expect(row.getByText('도시락을 드립니다.')).toBeVisible();
    expect(row.getByText('2099-12-03 08:15')).toBeVisible();
    expect(row.queryByText('답변 대기')).not.toBeInTheDocument();
  });

  it('[JOB-07] Given answer가 여러 줄인 문의, When 렌더, Then 줄마다 따로 보이고 "구인자 답변" 글자가 한 번만 있다', () => {
    render(
      <JobQuestionList
        items={[{ ...ANSWERED, answer: '도시락을 드립니다.\n물은 챙겨 오세요.' }]}
      />,
    );

    const row = within(screen.getByRole('listitem'));
    expect(row.getByText('도시락을 드립니다.')).toBeVisible();
    expect(row.getByText('물은 챙겨 오세요.')).toBeVisible();
    expect(row.getAllByText('구인자 답변')).toHaveLength(1);
  });

  it('[JOB-06] Given 0건, When 렌더, Then "아직 문의가 없어요."다', () => {
    render(<JobQuestionList items={[]} />);

    expect(screen.getByText('아직 문의가 없어요.')).toBeVisible();
    expect(screen.queryByRole('listitem')).not.toBeInTheDocument();
  });

  it('(ID 없음) Given renderActions, When 렌더, Then 행마다 그 결과를 보인다', () => {
    render(
      <JobQuestionList
        items={[WAITING, ANSWERED]}
        renderActions={(item) => <button type="button">동작 {item.id}</button>}
      />,
    );

    expect(screen.getByRole('button', { name: '동작 7' })).toBeVisible();
    expect(screen.getByRole('button', { name: '동작 8' })).toBeVisible();
  });
});
