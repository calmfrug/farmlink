export function FormErrorBox({ message }: { message: string }) {
  return (
    <div role="alert" className="rounded-xl bg-danger-soft px-4 py-3 text-sm text-danger">
      {message}
    </div>
  );
}
