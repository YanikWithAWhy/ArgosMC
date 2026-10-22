/** The Argos mark: one eye of the watchman, drawn like the eye on a peacock feather. */
export function ArgosMark({ className = "" }: { className?: string }) {
  return (
    <svg viewBox="0 0 32 32" aria-hidden className={className}>
      <path d="M16 3c7 0 13 6 14 13-1 7-7 13-14 13S3 23 2 16C3 9 9 3 16 3Z" fill="var(--teal)" />
      <circle cx="16" cy="16" r="7.5" fill="var(--bronze)" />
      <circle cx="16" cy="16" r="3.4" fill="var(--ink)" />
      <circle cx="17.6" cy="14.4" r="1.1" fill="var(--surface)" />
    </svg>
  );
}
