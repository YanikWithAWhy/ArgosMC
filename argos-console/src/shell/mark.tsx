/** The sign of the Console: three lanes of a trace, with the one stretch where they line up. */
export function ConsoleMark({ size = 22 }: { size?: number }) {
  return (
    <svg width={size} height={size} viewBox="0 0 24 24" aria-hidden className="console-mark">
      <path d="M3 4.5h9v3H3zM15 4.5h6v3h-6zM3 10.5h4v3H3zM10 10.5h11v3H10zM3 16.5h12v3H3zM18 16.5h3v3h-3z" fill="currentColor" opacity="0.42" />
      <path d="M10 4.5h2v3h-2zM10 10.5h2v3h-2zM10 16.5h2v3h-2z" fill="currentColor" />
    </svg>
  );
}
