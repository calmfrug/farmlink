import { cleanup, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { useState } from 'react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { useAuth } from '../auth/useAuth';
import { REPORT_CONTENT, withReportApi, type SentReport } from '../testing/reports';
import { expireSession, json, renderAt, type ApiHandler, queryAnyDialog } from '../testing/session';
import { ReportModal } from './ReportModal';
import type { ErrorCode } from '../api/apiError';
import type { FieldError } from '../api/apiError';

type Answer = () => Response;

function failure(status: number, code: ErrorCode, fieldErrors: readonly FieldError[] = []): Answer {
  return () => json(status, { code, message: '', fieldErrors });
}

function reportApi({
  create,
  reasons,
  sent = [],
}: { create?: Answer; reasons?: Answer; sent?: SentReport[] } = {}): ApiHandler {
  return withReportApi(() => undefined, sent, create, reasons);
}

type Ids = { targetId: number; jobPostId?: number; applicationId?: number; seekerPostId?: number };

function Host({ ids }: { ids: Ids }) {
  const [open, setOpen] = useState(true);
  return open ? <ReportModal {...ids} onClose={() => setOpen(false)} /> : <p>닫힘</p>;
}

function MemberHost({ ids }: { ids: Ids }) {
  return useAuth().status === 'member' && <Host ids={ids} />;
}

function enterAsMember(ids: Ids) {
  return renderAt({
    path: '/',
    session: 'USER',
    routes: <MemberHost ids={ids} />,
    handle: reportApi(),
  });
}

function enter(handle: ApiHandler, ids: Ids = { targetId: 12 }) {
  return renderAt({ path: '/', session: 'USER', routes: <Host ids={ids} />, handle });
}

async function fill(user: ReturnType<typeof userEvent.setup>, content = REPORT_CONTENT) {
  const dialog = within(await screen.findByRole('dialog'));
  await user.click(await dialog.findByRole('combobox', { name: '사유 유형' }));
  await user.click(await screen.findByRole('option', { name: '노쇼' }));
  await user.type(dialog.getByLabelText('신고 내용'), content);
  return dialog;
}

describe('신고 모달', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
    sessionStorage.clear();
  });

  it('[RPT-01] Given 모달 열림, When 사유 유형 선택 열기, Then GET /api/codes/REPORT_REASON의 코드가 보인다', async () => {
    enter(reportApi());
    const user = userEvent.setup();
    const dialog = within(await screen.findByRole('dialog'));

    await user.click(await dialog.findByRole('combobox', { name: '사유 유형' }));

    expect(await screen.findByRole('option', { name: '노쇼' })).toBeVisible();
    expect(screen.getByRole('option', { name: '폭언' })).toBeVisible();
  });

  it('[RPT-01] Given 사유 목록을 엶, When 항목 위에서 마우스를 누르는 중, Then 필수 오류가 없고 떼면 그 사유가 골라진다', async () => {
    enter(reportApi());
    const user = userEvent.setup();
    const dialog = within(await screen.findByRole('dialog'));
    const reason = await dialog.findByRole('combobox', { name: '사유 유형' });
    await user.click(reason);
    const option = await screen.findByRole('option', { name: '노쇼' });

    await user.pointer({ keys: '[MouseLeft>]', target: option });
    expect(reason).not.toHaveFocus();
    expect(reason).not.toHaveAttribute('aria-invalid', 'true');

    await user.pointer({ keys: '[/MouseLeft]', target: option });
    expect(reason).toHaveTextContent('노쇼');
  });

  it('[RPT-01] Given 신고를 쓰다 401, When 다른 대상과 같은 대상의 신고 모달을 차례로 엶, Then 같은 대상에서만 사유와 내용, 안내가 보인다', async () => {
    const user = userEvent.setup();
    const first = enterAsMember({ targetId: 12, jobPostId: 3 });
    await fill(user);
    await expireSession(first);

    enterAsMember({ targetId: 12, applicationId: 3 });
    expect(await screen.findByLabelText('신고 내용')).toHaveValue('');
    cleanup();

    enterAsMember({ targetId: 12, jobPostId: 3 });
    expect(await screen.findByLabelText('신고 내용')).toHaveValue(REPORT_CONTENT);
    expect(await screen.findByRole('combobox', { name: '사유 유형' })).toHaveTextContent('노쇼');
    expect(screen.getByText('로그아웃되기 전에 쓰던 내용을 불러왔어요.')).toBeVisible();
  });

  it('[RPT-01] Given 사유 유형 코드 조회가 500, When 모달 열림, Then 오류와 [다시 시도]가 보이고 모달의 [신고하기]는 비활성이며 요청하지 않는다', async () => {
    const user = userEvent.setup();
    const sent: SentReport[] = [];
    enter(reportApi({ sent, reasons: failure(500, 'INTERNAL_ERROR') }));
    const dialog = within(await screen.findByRole('dialog'));

    expect(
      await dialog.findByRole('button', { name: '다시 시도' }, { timeout: 3000 }),
    ).toBeVisible();
    const submit = dialog.getByRole('button', { name: '신고하기' });
    expect(submit).toHaveAttribute('aria-disabled', 'true');
    await user.click(submit);
    expect(sent).toHaveLength(0);
  });

  it('[RPT-01] Given reasonType이나 content가 비어 있음, When [신고하기], Then 요청하지 않고 그 필드 아래 필수 문구다', async () => {
    const user = userEvent.setup();
    const sent: SentReport[] = [];
    enter(reportApi({ sent }));
    const dialog = within(await screen.findByRole('dialog'));
    await dialog.findByRole('combobox', { name: '사유 유형' });

    await user.click(dialog.getByRole('button', { name: '신고하기' }));

    const required = await dialog.findAllByText('필수 항목입니다. 값을 입력하거나 고르세요.');
    expect(required).toHaveLength(2);
    expect(dialog.getByRole('combobox', { name: '사유 유형' })).toHaveAccessibleDescription(
      '필수 항목입니다. 값을 입력하거나 고르세요.',
    );
    expect(dialog.getByLabelText('신고 내용')).toHaveAccessibleDescription(
      '필수 항목입니다. 값을 입력하거나 고르세요.',
    );
    expect(sent).toHaveLength(0);
  });

  it('[RPT-01] Given 공고 상세 진입(targetId, jobPostId), When 제출, Then 본문에 그 값과 reasonType, content가 있고 applicationId는 없다', async () => {
    const user = userEvent.setup();
    const sent: SentReport[] = [];
    enter(reportApi({ sent }), { targetId: 12, jobPostId: 101 });
    const dialog = await fill(user);

    await user.click(dialog.getByRole('button', { name: '신고하기' }));

    await waitFor(() => expect(sent).toHaveLength(1));
    expect(sent[0]?.body).toEqual({
      targetId: 12,
      jobPostId: 101,
      reasonType: 'NO_SHOW',
      content: REPORT_CONTENT,
    });
  });

  it('[RPT-01] Given 구직 글 상세 진입(targetId, seekerPostId), When 제출, Then 본문에 seekerPostId가 있고 jobPostId와 applicationId는 없다', async () => {
    const user = userEvent.setup();
    const sent: SentReport[] = [];
    enter(reportApi({ sent }), { targetId: 7, seekerPostId: 5 });
    const dialog = await fill(user);

    await user.click(dialog.getByRole('button', { name: '신고하기' }));

    await waitFor(() => expect(sent).toHaveLength(1));
    expect(sent[0]?.body).toEqual({
      targetId: 7,
      seekerPostId: 5,
      reasonType: 'NO_SHOW',
      content: REPORT_CONTENT,
    });
  });

  it('[RPT-01] Given 신고 모달, When 사유 목록 조회, Then "부적절한 글"이 "기타" 앞에 보인다', async () => {
    const user = userEvent.setup();
    enter(reportApi());
    const dialog = within(await screen.findByRole('dialog'));

    await user.click(await dialog.findByRole('combobox', { name: '사유 유형' }));
    await screen.findByRole('option', { name: '부적절한 글' });
    const names = screen.getAllByRole('option').map((option) => option.textContent);
    expect(names.indexOf('부적절한 글')).toBeGreaterThan(-1);
    expect(names.indexOf('부적절한 글')).toBeLessThan(names.indexOf('기타'));
  });

  it('[RPT-01] Given 서버가 400(field seekerPostId)을 돌려줌, When 제출, Then 모달 상단 오류 박스에 서버 메시지가 보인다', async () => {
    const user = userEvent.setup();
    enter(
      reportApi({
        create: failure(400, 'INVALID_INPUT', [
          { field: 'seekerPostId', message: '선택할 수 없는 값입니다. 목록에서 다시 고르세요.' },
        ]),
      }),
      { targetId: 7, seekerPostId: 5 },
    );
    const dialog = await fill(user);

    await user.click(dialog.getByRole('button', { name: '신고하기' }));

    expect(
      await dialog.findByText('선택할 수 없는 값입니다. 목록에서 다시 고르세요.'),
    ).toBeVisible();
    expect(screen.getByRole('dialog')).toBeVisible();
  });

  it('[RPT-01] Given targetId만 있음, When 제출, Then 본문에 jobPostId와 applicationId가 없다', async () => {
    const user = userEvent.setup();
    const sent: SentReport[] = [];
    enter(reportApi({ sent }), { targetId: 12 });
    const dialog = await fill(user);

    await user.click(dialog.getByRole('button', { name: '신고하기' }));

    await waitFor(() => expect(sent).toHaveLength(1));
    expect(sent[0]?.body).toEqual({ targetId: 12, reasonType: 'NO_SHOW', content: REPORT_CONTENT });
  });

  it("[RPT-01] Given 제출 성공, When [신고하기], Then 모달이 닫히고 토스트 \"신고를 접수했어요\" 뒤 ['reports', 'mine']가 무효화된다", async () => {
    const user = userEvent.setup();
    const { client } = enter(reportApi());
    const invalidate = vi.spyOn(client, 'invalidateQueries');
    const dialog = await fill(user);

    await user.click(dialog.getByRole('button', { name: '신고하기' }));

    expect(await screen.findByText('신고를 접수했어요')).toBeVisible();
    expect(queryAnyDialog()).toBeNull();
    expect(invalidate).toHaveBeenCalledWith({ queryKey: ['reports', 'mine'] });
  });

  it('[RPT-01] Given 제출이 409 DUPLICATE, When [신고하기], Then 3절 DUPLICATE 문구 토스트와 함께 모달이 닫힌다', async () => {
    const user = userEvent.setup();
    enter(reportApi({ create: failure(409, 'DUPLICATE') }));
    const dialog = await fill(user);

    await user.click(dialog.getByRole('button', { name: '신고하기' }));

    expect(
      await screen.findByText('이미 처리된 요청이에요. 화면을 새로 불러왔어요.'),
    ).toBeVisible();
    expect(queryAnyDialog()).toBeNull();
  });

  it('[RPT-01] Given 제출이 500, When [신고하기], Then 토스트만 보이고 모달과 입력한 내용이 그대로다', async () => {
    const user = userEvent.setup();
    enter(reportApi({ create: failure(500, 'INTERNAL_ERROR') }));
    const dialog = await fill(user);

    await user.click(dialog.getByRole('button', { name: '신고하기' }));

    expect(await screen.findByText('잠시 문제가 생겼어요. 다시 시도해 주세요.')).toBeVisible();
    expect(screen.getByRole('dialog')).toBeVisible();
    expect(dialog.getByLabelText('신고 내용')).toHaveValue(REPORT_CONTENT);
  });

  it('[RPT-01] Given 제출이 400 INVALID_INPUT이고 fieldErrors에 content, When [신고하기], Then 모달 안 content 아래 서버 문구다', async () => {
    const user = userEvent.setup();
    enter(
      reportApi({
        create: failure(400, 'INVALID_INPUT', [{ field: 'content', message: '서버 신고 문구' }]),
      }),
    );
    const dialog = await fill(user);

    await user.click(dialog.getByRole('button', { name: '신고하기' }));

    expect(await dialog.findByText('서버 신고 문구')).toBeVisible();
    expect(dialog.getByLabelText('신고 내용')).toHaveAccessibleDescription('서버 신고 문구');
  });

  it('[RPT-01] Given 제출이 400 INVALID_INPUT이고 fieldErrors에 targetId, When [신고하기], Then 모달 상단 오류 박스에 서버 문구가 보이고 모달이 열려 있다', async () => {
    const user = userEvent.setup();
    enter(
      reportApi({
        create: failure(400, 'INVALID_INPUT', [
          { field: 'targetId', message: '선택할 수 없는 값입니다. 목록에서 다시 고르세요.' },
        ]),
      }),
    );
    const dialog = await fill(user);

    await user.click(dialog.getByRole('button', { name: '신고하기' }));

    expect(
      await dialog.findByText('선택할 수 없는 값입니다. 목록에서 다시 고르세요.'),
    ).toBeVisible();
    expect(screen.getByRole('dialog')).toBeVisible();
  });

  it('[RPT-01] Given 제출이 404 NOT_FOUND, When [신고하기], Then 3절 NOT_FOUND 토스트다', async () => {
    const user = userEvent.setup();
    enter(reportApi({ create: failure(404, 'NOT_FOUND') }));
    const dialog = await fill(user);

    await user.click(dialog.getByRole('button', { name: '신고하기' }));

    expect(await screen.findByText('요청한 내용을 찾을 수 없어요')).toBeVisible();
  });

  it('[RPT-01] Given 제출이 403 FORBIDDEN(두 회원 사이의 거래가 아님), When [신고하기], Then 3절 FORBIDDEN 문구 토스트다. 권한 없음 화면으로 바뀌지 않는다', async () => {
    const user = userEvent.setup();
    enter(reportApi({ create: failure(403, 'FORBIDDEN') }));
    const dialog = await fill(user);

    await user.click(dialog.getByRole('button', { name: '신고하기' }));

    expect(await screen.findByText('접근 권한이 없어요')).toBeVisible();
    expect(screen.queryByRole('heading', { name: '접근 권한이 없어요.' })).toBeNull();
  });

  it.each(['취소 클릭', 'Esc'])(
    '[RPT-01] Given [취소], When %s, Then 요청 없이 모달이 닫힌다',
    async (how) => {
      const user = userEvent.setup();
      const sent: SentReport[] = [];
      enter(reportApi({ sent }));
      const dialog = within(await screen.findByRole('dialog'));

      if (how === 'Esc') {
        await user.keyboard('{Escape}');
      } else {
        await user.click(dialog.getByRole('button', { name: '취소' }));
      }

      expect(queryAnyDialog()).toBeNull();
      expect(sent).toHaveLength(0);
    },
  );
});
