import { LoaderCircle } from "lucide-react";
import type { ButtonHTMLAttributes, ReactNode } from "react";

type Variant = "primary" | "secondary" | "quiet" | "danger";

const VARIANTS: Record<Variant, string> = {
  primary: "bg-teal text-on-teal hover:bg-teal-hover border-transparent",
  secondary: "bg-surface text-ink border-line-strong hover:bg-surface-2",
  quiet: "bg-transparent text-ink-2 border-transparent hover:bg-surface-2 hover:text-ink",
  danger: "bg-danger text-white dark:text-[#2a0c0a] border-transparent hover:opacity-90",
};

interface ButtonProps extends ButtonHTMLAttributes<HTMLButtonElement> {
  variant?: Variant;
  size?: "md" | "sm";
  /** Shown instead of the label while the action runs. */
  pending?: boolean;
  icon?: ReactNode;
}

/** The look of a button, for links that should look like one, e.g. Previous and Next above a case. */
export function buttonClass(variant: Variant = "secondary", size: "md" | "sm" = "md"): string {
  const sizing = size === "sm" ? "min-h-8 px-2.5 text-[0.8125rem] gap-1.5" : "min-h-10 px-3.5 gap-2";
  return `inline-flex items-center justify-center rounded-md border font-medium no-underline transition-colors
    duration-150 disabled:opacity-55 ${sizing} ${VARIANTS[variant]}`;
}

export function Button({ variant = "secondary", size = "md", pending = false, icon, className = "", children,
  disabled, type = "button", ...rest }: ButtonProps) {
  return (
    <button
      type={type}
      disabled={disabled || pending}
      aria-busy={pending || undefined}
      className={`${buttonClass(variant, size)} ${className}`}
      {...rest}
    >
      {pending ? <LoaderCircle aria-hidden className="size-4 animate-spin" /> : icon}
      {children}
    </button>
  );
}
