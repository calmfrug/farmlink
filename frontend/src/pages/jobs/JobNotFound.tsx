import { StatusPage } from '../../components/StatusPage';

export const JOB_ID = /^[1-9]\d*$/;

export function JobNotFound() {
  return <StatusPage title="공고를 찾을 수 없습니다." link={{ to: '/jobs', label: '목록으로' }} />;
}
