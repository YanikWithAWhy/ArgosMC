import { createContext, use, useRef, useState, type ReactNode } from "react";
import { Cancelled } from "../core/query";
import { Button } from "./button";
import { Field, TextArea } from "./field";
import { Modal } from "./overlay";

interface Question {
  title: string;
  body?: ReactNode;
  /** What the button does, as a verb: "Lock account". */
  action: string;
  danger?: boolean;
  reason?: { label: string; hint?: string; required?: boolean; max: number; value?: string };
}

type Ask = (question: Question) => Promise<string>;

const AskContext = createContext<Ask>(() => Promise.reject(new Cancelled()));

/**
 * Asks before something happens and gives back the reason that was typed, or "" when none was asked for. Closing the
 * dialog throws Cancelled, which useAction leaves alone.
 */
export const useAsk = () => use(AskContext);

export function AskHost({ children }: { children: ReactNode }) {
  const [question, setQuestion] = useState<Question | null>(null);
  const [open, setOpen] = useState(false);
  const [text, setText] = useState("");
  const [missing, setMissing] = useState(false);
  const answer = useRef<{ resolve: (reason: string) => void; reject: (error: Error) => void }>(null);

  const [ask] = useState<Ask>(() => (next: Question) => new Promise<string>((resolve, reject) => {
    answer.current?.reject(new Cancelled());
    answer.current = { resolve, reject };
    setText(next.reason?.value ?? "");
    setMissing(false);
    setQuestion(next);
    setOpen(true);
  }));

  const close = () => {
    setOpen(false);
    answer.current?.reject(new Cancelled());
    answer.current = null;
  };
  const submit = () => {
    if (question?.reason?.required && !text.trim()) {
      setMissing(true);
      return;
    }
    setOpen(false);
    answer.current?.resolve(text.trim());
    answer.current = null;
  };

  return (
    <AskContext value={ask}>
      {children}
      <Modal
        open={open}
        onClose={close}
        onSubmit={submit}
        title={question?.title}
        description={question?.body}
        footer={(
          <>
            <Button onClick={close}>Cancel</Button>
            <Button type="submit" tone={question?.danger ? "danger" : "primary"}>{question?.action}</Button>
          </>
        )}
      >
        {question?.reason ? (
          <Field label={question.reason.label} hint={question.reason.hint}
            aside={question.reason.required ? `${text.length}/${question.reason.max}` : "optional"}
            error={missing && !text.trim() ? "Write a reason first" : null}>
            <TextArea value={text} onChange={setText} maxLength={question.reason.max} rows={3} />
          </Field>
        ) : null}
      </Modal>
    </AskContext>
  );
}
