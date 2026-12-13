/** Names fall back to ids when the directory fails; say so rather than look broken. */
export function DirectoryNotice({ failed }: { failed: boolean }) {
  if (!failed) return null;
  return (
    <p role="status" className="px-5 py-2 text-sm text-text-muted">
      Supplier names could not be loaded, so ids are shown instead.
    </p>
  );
}
