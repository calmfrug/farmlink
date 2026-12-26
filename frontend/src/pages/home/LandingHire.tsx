import { useState } from 'react';
import { Button } from '../../components/Button';
import { ButtonLink } from '../../components/ButtonLink';
import { Card } from '../../components/Card';
import { Rating } from '../../components/Rating';
import { SeatBar } from '../../components/SeatBar';

const HEADCOUNT = 4;
const ALREADY_ACCEPTED = 2;
const PEOPLE = [
  { name: '이일손', rating: 4.9, workCount: 41, noShowCount: 0 },
  { name: '오미영', rating: 4.6, workCount: 6, noShowCount: 0 },
  { name: '장태식', rating: 3.8, workCount: 9, noShowCount: 1 },
] as const;

function ApplicantsExample() {
  const [accepted, setAccepted] = useState<readonly string[]>([]);
  const filled = ALREADY_ACCEPTED + accepted.length;
  const isFull = filled >= HEADCOUNT;
  return (
    <Card label="지원자 고르기 예시">
      <header>
        <h3>12월 28일 딸기 수확</h3>
        <SeatBar filled={filled} total={HEADCOUNT} />
      </header>
      <ul>
        {PEOPLE.map(({ name, rating, workCount, noShowCount }) => {
          const isAccepted = accepted.includes(name);
          return (
            <li key={name}>
              <b>{name}</b>
              <Rating value={rating} />
              <p>{workCount}번 일함</p>
              {noShowCount > 0 && <p className="seats-last">노쇼 {noShowCount}번</p>}
              <Button
                aria-label={`${name} ${isAccepted ? '수락함' : '수락'}`}
                disabled={isAccepted || isFull}
                onClick={() => setAccepted([...accepted, name])}
              >
                {isAccepted ? '수락함' : '수락'}
              </Button>
            </li>
          );
        })}
      </ul>
      <p role="status">{isFull ? '네 명이 다 찼어요.' : '눌러 볼 수 있는 예시예요.'}</p>
    </Card>
  );
}

export function LandingHire() {
  return (
    <section aria-labelledby="landing-hire-title" className="landing-hire">
      <header>
        <h2 id="landing-hire-title">일손 구하기</h2>
        <p>
          날짜와 시간, 시급이나 일당을 적어 공고를 올려요. 지원한 사람의 평점과 일한 횟수를 보고
          고를 수 있어요.
        </p>
        <ButtonLink to="/jobs/new">공고 등록하기</ButtonLink>
      </header>
      <ApplicantsExample />
    </section>
  );
}
