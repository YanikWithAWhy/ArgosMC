import { Copy } from "lucide-react";
import { useState } from "react";
import { Button } from "./Button";

/** Backup codes, shown once. Copying puts all of them on the clipboard, one per line. */
export function BackupCodeList({ codes }: { codes: string[] }) {
  const [copied, setCopied] = useState(false);
  async function copy() {
    try {
      await navigator.clipboard.writeText(codes.join("\n"));
      setCopied(true);
    } catch {
      setCopied(false);
    }
  }
  return (
    <div className="flex flex-col gap-3 rounded-xl border border-bronze/50 bg-bronze-soft p-4">
      <p className="font-medium">Store these codes somewhere safe now. They are not shown again.</p>
      <ol className="m-0 grid list-none grid-cols-2 gap-x-6 gap-y-1 p-0 sm:grid-cols-3">
        {codes.map((code) => (
          <li key={code} className="wide select-all font-semibold tracking-wide">{code}</li>
        ))}
      </ol>
      <div className="flex items-center gap-3">
        <Button size="sm" onClick={copy} icon={<Copy aria-hidden className="size-4" />}>Copy all</Button>
        <span role="status" className="text-[0.8125rem] text-ink-2">{copied ? "Copied" : ""}</span>
      </div>
    </div>
  );
}
