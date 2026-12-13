import { useCloseSeekerPost } from '../../api/hooks/useSeekerPosts';
import { Button } from '../Button';
import { GlassModal } from '../ui/glass/GlassModal';

export function CloseSeekerPostModal({ postId, onClose }: { postId: number; onClose: () => void }) {
  const close = useCloseSeekerPost();
  return (
    <GlassModal
      title="구직 글을 마감할까요?"
      description="마감해도 이미 받은 제안에는 응답할 수 있어요."
      closeDisabled={close.isPending}
      onClose={onClose}
      actions={
        <Button
          pending={close.isPending}
          variant="danger"
          className="flex-1"
          disabled={close.isPending}
          onClick={() => close.mutate(postId, { onSettled: onClose })}
        >
          마감
        </Button>
      }
    />
  );
}
