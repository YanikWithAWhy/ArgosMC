import { Dialog } from "@base-ui/react/dialog";
import { Menu as BaseMenu } from "@base-ui/react/menu";
import { Popover as BasePopover } from "@base-ui/react/popover";
import { X, type LucideIcon } from "lucide-react";
import { useRef, type ReactElement, type ReactNode } from "react";
import { Link } from "react-router";
import { cameFrom } from "./focus";

interface PanelProps {
  open: boolean;
  onClose: () => void;
  title: ReactNode;
  description?: ReactNode;
  children?: ReactNode;
  /** Buttons at the lower edge; the main one last. */
  footer?: ReactNode;
  /** With `onSubmit` the panel is a form, and Enter in a field sends it. */
  onSubmit?: () => void;
  wide?: boolean;
}

function Surface({ kind, open, onClose, title, description, children, footer, onSubmit, wide }: PanelProps & { kind: "modal" | "sheet" }) {
  const popup = useRef<HTMLDivElement>(null);
  const inside = (
    <>
      <header className="panel-top">
        <div className="grow">
          <Dialog.Title className="panel-title">{title}</Dialog.Title>
          {description ? <Dialog.Description className="soft" render={<div />}>{description}</Dialog.Description> : null}
        </div>
        <Dialog.Close className="icon-btn" aria-label="Close"><X size={18} aria-hidden /></Dialog.Close>
      </header>
      {children ? <div className="panel-body">{children}</div> : null}
      {footer ? <footer className="panel-foot">{footer}</footer> : null}
    </>
  );
  return (
    <Dialog.Root open={open} onOpenChange={(next) => !next && onClose()}>
      <Dialog.Portal>
        <Dialog.Backdrop className="scrim" />
        <Dialog.Viewport className={`${kind}-place`}>
          <Dialog.Popup ref={popup} className={`${kind}${wide ? " wide" : ""}`} finalFocus={() => cameFrom(popup.current)}
            // A question starts in its first field, except where that would throw a keyboard over it.
            initialFocus={kind === "modal" ? (by) => (by === "touch" ? null : popup.current?.querySelector<HTMLElement>(".panel-body :is(input, textarea)")) ?? true : undefined}>
            {onSubmit ? (
              <form className="panel-form" noValidate onSubmit={(event) => {
                event.preventDefault();
                event.stopPropagation();
                onSubmit();
              }}>{inside}</form>
            ) : inside}
          </Dialog.Popup>
        </Dialog.Viewport>
      </Dialog.Portal>
    </Dialog.Root>
  );
}

/** Asks for something before it goes on. Comes up in the middle; from below on a phone. */
export const Modal = (props: PanelProps) => <Surface kind="modal" {...props} />;

/** Shows or edits one thing of a list without leaving the list. Slides in from the right. */
export const Sheet = (props: PanelProps) => <Surface kind="sheet" {...props} />;

export function Menu({ trigger, children, align = "end" }: {
  trigger: ReactElement<Record<string, unknown>>;
  children: ReactNode;
  align?: "start" | "end";
}) {
  return (
    <BaseMenu.Root>
      <BaseMenu.Trigger render={trigger} />
      <BaseMenu.Portal>
        <BaseMenu.Positioner className="layer" sideOffset={6} align={align}>
          <BaseMenu.Popup className="popup menu">{children}</BaseMenu.Popup>
        </BaseMenu.Positioner>
      </BaseMenu.Portal>
    </BaseMenu.Root>
  );
}

export function MenuItem({ icon: Icon, children, onSelect, to, danger, disabled }: {
  icon?: LucideIcon;
  children: ReactNode;
  onSelect?: () => void;
  to?: string;
  danger?: boolean;
  disabled?: boolean;
}) {
  const className = `menu-item${danger ? " tone-critical" : ""}`;
  const inside = <>{Icon ? <Icon size={16} aria-hidden /> : null}<span className="grow">{children}</span></>;
  return to
    ? <BaseMenu.LinkItem className={className} render={<Link to={to} />} closeOnClick>{inside}</BaseMenu.LinkItem>
    : <BaseMenu.Item className={className} onClick={onSelect} disabled={disabled}>{inside}</BaseMenu.Item>;
}

export const MenuLine = () => <BaseMenu.Separator className="menu-line" />;

export function Popover({ trigger, children, title, open, onOpenChange }: {
  trigger: ReactElement<Record<string, unknown>>;
  title: string;
  children: ReactNode;
  open?: boolean;
  onOpenChange?: (open: boolean) => void;
}) {
  return (
    <BasePopover.Root open={open} onOpenChange={onOpenChange}>
      <BasePopover.Trigger render={trigger} />
      <BasePopover.Portal>
        <BasePopover.Positioner className="layer" sideOffset={8} align="end">
          <BasePopover.Popup className="popup popover">
            <BasePopover.Title className="sr-only">{title}</BasePopover.Title>
            {children}
          </BasePopover.Popup>
        </BasePopover.Positioner>
      </BasePopover.Portal>
    </BasePopover.Root>
  );
}
