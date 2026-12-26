import { Download } from "lucide-react";
import { Button, CopyButton } from "./button";

/** Backup codes, shown once: to read, to copy or to keep as a file. */
export function BackupCodes({ codes, name }: { codes: string[]; name: string }) {
  const save = () => {
    const url = URL.createObjectURL(new Blob([
      `Argos Console backup codes for ${name}\nEach code works once instead of the code from the app.\n\n${codes.join("\n")}\n`,
    ], { type: "text/plain" }));
    const link = document.createElement("a");
    link.href = url;
    link.download = "argos-backup-codes.txt";
    link.click();
    URL.revokeObjectURL(url);
  };
  return (
    <div className="stack gap-3">
      <ol className="codes">{codes.map((code) => <li key={code}>{code}</li>)}</ol>
      <div className="line">
        <CopyButton text={codes.join("\n")} label="Copy codes" />
        <Button icon={Download} onClick={save}>Download</Button>
      </div>
    </div>
  );
}
