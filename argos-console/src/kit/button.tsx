import { Button as BaseButton } from "@base-ui/react/button";
import { Tooltip } from "@base-ui/react/tooltip";
import { Check, Copy as CopyIcon, LoaderCircle, type LucideIcon } from "lucide-react";
import { useEffect, useRef, useState, type ComponentProps, type MouseEvent, type ReactElement, type ReactNode } from "react";
import { Link } from "react-router";
import { Turn } from "./motion";
import { notify } from "./toast";

type Tone = "primary" | "plain" | "quiet" | "danger";

interface Look {
  tone?: Tone;
  small?: boolean;
  icon?: LucideIcon;
}

const lookOf = ({ tone = "plain", small }: Look) => `btn btn-${tone}${small ? " btn-small" : ""}`;

interface ButtonProps extends Omit<ComponentProps<"button">, "ref">, Look {
  /** The action is running: stays focused, cannot be pressed again. */
  busy?: boolean;
}

export function Button({ tone, small, icon: Icon, busy, disabled, className = "", children, type = "button", ...rest }: ButtonProps) {
  return (
    <BaseButton
      {...rest}
      type={type}
      className={`${lookOf({ tone, small })} ${className}`}
      disabled={disabled || busy}
      focusableWhenDisabled={busy}
      aria-busy={busy || undefined}
    >
      {busy ? <span className="spin" aria-hidden><LoaderCircle size={16} /></span> : Icon ? <Icon size={16} aria-hidden /> : null}
      {children}
    </BaseButton>
  );
}

export function ButtonLink({ tone, small, icon: Icon, to, children, ...rest }: Look & Omit<ComponentProps<typeof Link>, "className">) {
  return (
    <Link {...rest} to={to} className={lookOf({ tone, small })}>
      {Icon ? <Icon size={16} aria-hidden /> : null}
      {children}
    </Link>
  );
}

/** Explains something on hover and focus. For names of icon buttons use IconButton. */
export function Tip({ text, children }: { text: ReactNode; children: ReactElement<Record<string, unknown>> }) {
  return (
    <Tooltip.Root>
      <Tooltip.Trigger render={children} />
      <Tooltip.Portal>
        <Tooltip.Positioner sideOffset={6} className="layer">
          <Tooltip.Popup className="tip">{text}</Tooltip.Popup>
        </Tooltip.Positioner>
      </Tooltip.Portal>
    </Tooltip.Root>
  );
}

interface IconButtonProps extends Omit<ComponentProps<"button">, "ref" | "className"> {
  label: string;
  icon: LucideIcon;
  busy?: boolean;
}

export function IconButton({ label, icon: Icon, busy, disabled, ...rest }: IconButtonProps) {
  return (
    <Tip text={label}>
      <BaseButton
        {...rest}
        type="button"
        aria-label={label}
        className="icon-btn"
        disabled={disabled || busy}
        focusableWhenDisabled
      >
        {busy ? <span className="spin" aria-hidden><LoaderCircle size={17} /></span> : <Icon size={17} aria-hidden />}
      </BaseButton>
    </Tip>
  );
}

/** Browsers only have a clipboard for pages on https. A Console on plain http copies the old way, from a field that nobody sees. */
async function toClipboard(text: string, button: HTMLElement): Promise<boolean> {
  try {
    await navigator.clipboard.writeText(text);
    return true;
  } catch {
    const field = document.createElement("textarea");
    field.className = "sr-only";
    field.readOnly = true;
    field.value = text;
    // Right beside the button, because a dialog does not let the focus out.
    button.after(field);
    field.select();
    const done = document.execCommand("copy");
    field.remove();
    button.focus({ preventScroll: true });
    return done;
  }
}

function useCopy(text: string) {
  const [copied, setCopied] = useState(false);
  const timer = useRef<number>(undefined);
  useEffect(() => () => window.clearTimeout(timer.current), []);
  const copy = async ({ currentTarget }: MouseEvent<HTMLButtonElement>) => {
    const done = await toClipboard(text, currentTarget);
    window.clearTimeout(timer.current);
    setCopied(done);
    if (done) {
      timer.current = window.setTimeout(() => setCopied(false), 1800);
    } else {
      notify.failed(new Error("The browser does not allow copying here. Select the text and copy it by hand."));
    }
  };
  return { copied, copy };
}

/** Stands right behind an ID in a line of text and copies it. */
export function Copy({ text, label }: { text: string; label: string }) {
  const { copied, copy } = useCopy(text);
  return (
    <>
      <Tip text={copied ? "Copied" : label}>
        <button type="button" className="copy" aria-label={label} onClick={(event) => void copy(event)}>
          <Turn id={copied ? "done" : "copy"}>{copied ? <Check size={14} className="tone-good" /> : <CopyIcon size={14} />}</Turn>
        </button>
      </Tip>
      <span className="sr-only" role="status">{copied ? "Copied" : ""}</span>
    </>
  );
}

/** Copies a text; the icon turns into a tick to say it worked. */
export function CopyButton({ text, label = "Copy", small }: { text: string; label?: string; small?: boolean }) {
  const { copied, copy } = useCopy(text);
  const icon = <Turn id={copied ? "done" : "copy"}>{copied ? <Check size={16} className="tone-good" /> : <CopyIcon size={16} />}</Turn>;
  return (
    <>
      {small ? (
        <Tip text={copied ? "Copied" : label}>
          <button type="button" className="icon-btn" aria-label={label} onClick={(event) => void copy(event)}>{icon}</button>
        </Tip>
      ) : (
        <button type="button" className="btn btn-plain" onClick={(event) => void copy(event)}>{icon}{copied ? "Copied" : label}</button>
      )}
      <span className="sr-only" role="status">{copied ? "Copied" : ""}</span>
    </>
  );
}
