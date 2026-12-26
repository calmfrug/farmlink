import { useState, type FormEvent } from 'react';
import { flushSync } from 'react-dom';
import { HStack, VStack } from '@astryxdesign/core/Layout';
import { Link } from '@astryxdesign/core/Link';
import { Text } from '@astryxdesign/core/Text';
import { useNavigate, useParams } from 'react-router-dom';
import type { CodeOption } from '../../api/hooks/useCodes';
import {
  useCreateSeekerPost,
  useSeekerPostDetail,
  useUpdateSeekerPost,
  type SeekerPostDetail,
  type SeekerPostRequest,
  type SeekerPostUpdateRequest,
} from '../../api/hooks/useSeekerPosts';
import { ApiError } from '../../api/client';
import { useAuth } from '../../auth/useAuth';
import { QueryArea } from '../../components/QueryArea';
import { Button } from '../../components/Button';
import { CodeSelectField } from '../../components/CodeSelectField';
import { DraftNotice } from '../../components/DraftNotice';
import { Forbidden } from '../../components/Forbidden';
import { FieldPair } from '../../components/FieldPair';
import { FormActions } from '../../components/FormActions';
import { FormErrorBox } from '../../components/FormErrorBox';
import { Input } from '../../components/Input';
import { JobCalendar } from '../../components/JobCalendar';
import { Page, PagePanel } from '../../components/Page';
import { PageHeader } from '../../components/PageHeader';
import { PayTypeField, type PayType } from '../../components/PayTypeField';
import { SkeletonRows } from '../../components/Skeleton';
import { StatusPage } from '../../components/StatusPage';
import { Textarea } from '../../components/Textarea';
import { useToast } from '../../components/Toast';
import { todayKst } from '../../lib/date';
import { withSeparators } from '../../lib/format';
import { isEntityId } from '../../lib/ids';
import { LIMITS } from '../../lib/limits';
import { useDraft } from '../../lib/useDraft';
import { useForm } from '../../lib/useForm';
import { useLeaveGuard } from '../../lib/useLeaveGuard';
import {
  availableDatesRule,
  desiredHourlyWageRule,
  desiredWageRule,
  withoutSeparators,
  introRule,
  required,
  titleRule,
  type Rules,
} from '../../lib/validation';
import { desiredPayLabel } from '../../lib/workTime';

type SeekerPostFormValues = {
  title: string;
  regionCode: string;
  workTypeCode: string;
  desiredWageType: PayType;
  desiredWage: string;
  availableDates: string[];
  intro: string;
};

const MY_POSTS = '/my/seeker-posts';
const UNCHANGED_ID = 'seeker-post-unchanged';
const NOTICE = '로그인한 회원만 구직 글을 볼 수 있어요. 연락처는 제안을 수락한 뒤에만 서로 보여요.';

const EMPTY_VALUES: SeekerPostFormValues = {
  title: '',
  regionCode: '',
  workTypeCode: '',
  desiredWageType: 'DAILY',
  desiredWage: '',
  availableDates: [],
  intro: '',
};

const RULES: Rules<SeekerPostFormValues> = {
  title: [titleRule],
  regionCode: [required],
  desiredWage: [
    required,
    (value, { desiredWageType }) =>
      desiredWageType === 'HOURLY' ? desiredHourlyWageRule(value) : desiredWageRule(value),
  ],
  availableDates: [availableDatesRule],
  intro: [introRule],
};

function valuesOf(post: SeekerPostDetail): SeekerPostFormValues {
  return {
    title: post.title,
    regionCode: post.regionCode,
    workTypeCode: post.workTypeCode ?? '',
    desiredWageType: post.desiredWageType,
    desiredWage: withSeparators(String(post.desiredWage)),
    availableDates: post.availableDates.filter((date) => date > todayKst()).sort(),
    intro: post.intro ?? '',
  };
}

function createBody(values: SeekerPostFormValues): SeekerPostRequest {
  const body: SeekerPostRequest = {
    title: values.title,
    regionCode: values.regionCode,
    desiredWageType: values.desiredWageType,
    desiredWage: Number(withoutSeparators(values.desiredWage)),
    availableDates: values.availableDates,
  };
  if (values.workTypeCode !== '') {
    body.workTypeCode = values.workTypeCode;
  }
  if (values.intro !== '') {
    body.intro = values.intro;
  }
  return body;
}

function changedFields(
  values: SeekerPostFormValues,
  initial: SeekerPostFormValues,
): SeekerPostUpdateRequest {
  const body: SeekerPostUpdateRequest = {};
  if (values.title !== initial.title) {
    body.title = values.title;
  }
  if (values.regionCode !== initial.regionCode) {
    body.regionCode = values.regionCode;
  }
  if (values.workTypeCode !== initial.workTypeCode) {
    body.workTypeCode = values.workTypeCode === '' ? null : values.workTypeCode;
  }
  const desiredWage = withoutSeparators(values.desiredWage);
  if (values.desiredWageType !== initial.desiredWageType) {
    body.desiredWageType = values.desiredWageType;
    body.desiredWage = Number(desiredWage);
  } else if (desiredWage !== withoutSeparators(initial.desiredWage)) {
    body.desiredWage = Number(desiredWage);
  }
  if (values.availableDates.join() !== initial.availableDates.join()) {
    body.availableDates = values.availableDates;
  }
  if (values.intro !== initial.intro) {
    body.intro = values.intro === '' ? null : values.intro;
  }
  return body;
}

function SeekerPostForm({
  draftName,
  initial,
  label,
  submitLabel,
  pending,
  unchanged,
  mode,
  current = {},
  onSubmit,
}: {
  draftName: string;
  initial: SeekerPostFormValues;
  label: string;
  submitLabel: string;
  pending: boolean;
  unchanged: (values: SeekerPostFormValues) => boolean;
  mode: 'create' | 'edit';
  current?: { regionCode?: CodeOption; workTypeCode?: CodeOption };
  onSubmit: (
    values: SeekerPostFormValues,
    handlers: { onError: (error: unknown) => void; leave: () => void },
  ) => void;
}) {
  const form = useForm(initial, RULES, {}, useDraft(draftName));
  const navigate = useNavigate();
  const [duplicate, setDuplicate] = useState<string | null>(null);
  const [leaving, setLeaving] = useState(false);
  const dirty = JSON.stringify(form.values) !== JSON.stringify(initial);
  const leaveGuard = useLeaveGuard(dirty && !leaving, mode);
  const showUnchanged = !pending && unchanged(form.values);

  function leave(): void {
    flushSync(() => setLeaving(true));
    void navigate(MY_POSTS);
  }

  function changeWageType(next: PayType): void {
    if (next !== form.values.desiredWageType) {
      form.change('desiredWageType', next);
      form.change('desiredWage', '');
    }
  }

  function submit(event: FormEvent<HTMLFormElement>): void {
    event.preventDefault();
    const element = event.currentTarget;
    if (unchanged(form.values) || !form.validateForSubmit(element)) {
      return;
    }
    setDuplicate(null);
    onSubmit(form.values, {
      leave,
      onError: (error) => {
        if (
          error instanceof ApiError &&
          error.code === 'DUPLICATE' &&
          error.fieldErrors.length === 0
        ) {
          setDuplicate(error.message);
          return;
        }
        form.showError(error, element);
      },
    });
  }

  return (
    <form aria-label={label} noValidate onSubmit={submit}>
      <VStack gap={6}>
        <DraftNotice restored={form.restored} />
        {duplicate !== null && (
          <VStack gap={2} hAlign="start">
            <FormErrorBox message={duplicate} />
            <Link href={MY_POSTS}>내 구직 글 보기</Link>
          </VStack>
        )}
        {form.formError !== null && <FormErrorBox message={form.formError} />}
        <PagePanel title="일할 수 있는 날">
          <JobCalendar
            name="availableDates"
            label="일할 수 있는 날"
            selected={form.values.availableDates}
            onChange={(dates) => form.change('availableDates', dates)}
            error={form.errors.availableDates}
          />
        </PagePanel>
        <PagePanel title="기본 정보">
          <Input
            label="제목"
            name="title"
            value={form.values.title}
            onChange={(event) => form.change('title', event.target.value)}
            onBlur={() => form.blur('title')}
            error={form.errors.title}
          />
          <FieldPair>
            <CodeSelectField
              label="지역"
              name="regionCode"
              group="REGION"
              current={current.regionCode}
              value={form.values.regionCode}
              onChange={(value) => form.change('regionCode', value)}
              onBlur={() => form.blur('regionCode')}
              error={form.errors.regionCode}
            />
            <CodeSelectField
              label="작업 종류"
              mark="optional"
              name="workTypeCode"
              group="WORK_TYPE"
              emptyLabel="작업 무관"
              current={current.workTypeCode}
              value={form.values.workTypeCode}
              onChange={(value) => form.change('workTypeCode', value)}
              onBlur={() => form.blur('workTypeCode')}
              error={form.errors.workTypeCode}
            />
          </FieldPair>
          <FieldPair>
            <PayTypeField
              label="희망 급여"
              name="desiredWageType"
              value={form.values.desiredWageType}
              onChange={changeWageType}
            />
            <Input
              label={`${desiredPayLabel(form.values.desiredWageType)}(원)`}
              name="desiredWage"
              inputMode="numeric"
              value={form.values.desiredWage}
              onChange={(event) => form.change('desiredWage', event.target.value)}
              onBlur={() => {
                form.change(
                  'desiredWage',
                  withSeparators(withoutSeparators(form.values.desiredWage)),
                );
                form.blur('desiredWage');
              }}
              error={form.errors.desiredWage}
            />
          </FieldPair>
        </PagePanel>
        <PagePanel>
          <VStack gap={2}>
            <Textarea
              label="소개"
              mark="optional"
              name="intro"
              value={form.values.intro}
              onChange={(event) => form.change('intro', event.target.value)}
              onBlur={() => form.blur('intro')}
              error={form.errors.intro}
            />
            <HStack justify="end">
              <Text color="secondary" hasTabularNumbers>
                {`${form.values.intro.length}/${LIMITS.INTRO_MAX}`}
              </Text>
            </HStack>
          </VStack>
        </PagePanel>
        <FormActions
          note={
            showUnchanged && (
              <Text id={UNCHANGED_ID} color="secondary">
                바꾼 내용이 없어요.
              </Text>
            )
          }
        >
          <Button variant="secondary" size="lg" onClick={() => void navigate(MY_POSTS)}>
            취소
          </Button>
          <Button
            pending={pending}
            type="submit"
            size="lg"
            disabled={pending || unchanged(form.values)}
            aria-describedby={showUnchanged ? UNCHANGED_ID : undefined}
          >
            {submitLabel}
          </Button>
        </FormActions>
        {leaveGuard}
      </VStack>
    </form>
  );
}

function NewSeekerPost() {
  const create = useCreateSeekerPost();
  const toast = useToast();
  return (
    <SeekerPostForm
      draftName="seeker-post-new"
      initial={EMPTY_VALUES}
      label="구직 글 쓰기"
      submitLabel="올리기"
      pending={create.isPending}
      unchanged={() => false}
      mode="create"
      onSubmit={(values, { onError, leave }) =>
        create.mutate(createBody(values), {
          onSuccess: () => {
            toast.show('구직 글을 올렸어요');
            leave();
          },
          onError,
        })
      }
    />
  );
}

function EditSeekerPost({ post }: { post: SeekerPostDetail }) {
  const [initial] = useState(() => valuesOf(post));
  const update = useUpdateSeekerPost(post.id);
  const toast = useToast();
  return (
    <SeekerPostForm
      draftName={`seeker-post-edit.${post.id}`}
      initial={initial}
      label="구직 글 수정"
      submitLabel="저장"
      pending={update.isPending}
      unchanged={(values) => Object.keys(changedFields(values, initial)).length === 0}
      mode="edit"
      current={{
        regionCode: { code: post.regionCode, codeName: post.regionName },
        workTypeCode:
          post.workTypeCode === undefined || post.workTypeCode === null
            ? undefined
            : { code: post.workTypeCode, codeName: post.workTypeName ?? post.workTypeCode },
      }}
      onSubmit={(values, { onError, leave }) =>
        update.mutate(changedFields(values, initial), {
          onSuccess: () => {
            toast.show('구직 글을 고쳤어요');
            leave();
          },
          onError,
        })
      }
    />
  );
}

function SeekerPostNotFound() {
  return (
    <StatusPage title="구직 글을 찾을 수 없어요." link={{ to: MY_POSTS, label: '내 구직 글' }} />
  );
}

function EditContent({ id }: { id: number }) {
  const detail = useSeekerPostDetail(id);
  const auth = useAuth();
  if (auth.status !== 'member') {
    return <SkeletonRows rows={5} />;
  }
  return (
    <QueryArea query={detail} rows={5} notFound={<SeekerPostNotFound />}>
      {(post) => {
        if (!post.mine || post.status !== 'OPEN') {
          return <Forbidden home="user" />;
        }
        return (
          <>
            <PageHeader title="구직 글 수정" description={NOTICE} />
            <EditSeekerPost post={post} />
          </>
        );
      }}
    </QueryArea>
  );
}

export function SeekerPostFormPage() {
  const { id } = useParams();
  return (
    <Page width="slim">
      {id === undefined && (
        <>
          <PageHeader title="구직 글 쓰기" description={NOTICE} />
          <NewSeekerPost />
        </>
      )}
      {id !== undefined && isEntityId(id) && <EditContent id={Number(id)} />}
      {id !== undefined && !isEntityId(id) && <SeekerPostNotFound />}
    </Page>
  );
}
