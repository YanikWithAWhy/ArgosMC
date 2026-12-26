import { Checkbox } from "@base-ui/react/checkbox";
import { Field as BaseField } from "@base-ui/react/field";
import { Select } from "@base-ui/react/select";
import { Switch } from "@base-ui/react/switch";
import { Check, ChevronsUpDown, Eye, EyeOff, Search, X, type LucideIcon } from "lucide-react";
import { useEffect, useId, useRef, useState, type ComponentProps, type ReactNode } from "react";
import { m, settle } from "./motion";

interface FieldProps {
  label: ReactNode;
  hint?: ReactNode;
  error?: string | null;
  /** Shown beside the label: "optional", or a counter. */
  aside?: ReactNode;
  children: ReactNode;
}

/** Label, control, help and error belong together; the control inside is connected to all of them. */
export function Field({ label, hint, error, aside, children }: FieldProps) {
  return (
    <BaseField.Root className="field" invalid={Boolean(error)}>
      <div className="field-top">
        <BaseField.Label className="field-label">{label}</BaseField.Label>
        {aside ? <span className="small muted">{aside}</span> : null}
      </div>
      {children}
      {hint ? <BaseField.Description className="field-hint">{hint}</BaseField.Description> : null}
      <BaseField.Error className="field-error" match={Boolean(error)}>{error}</BaseField.Error>
    </BaseField.Root>
  );
}

type TextProps = Omit<ComponentProps<"input">, "onChange" | "value" | "ref" | "defaultValue"> & {
  value: string;
  onChange: (value: string) => void;
};

export function TextInput({ value, onChange, className = "", ...rest }: TextProps) {
  return (
    <BaseField.Control
      {...rest}
      value={value}
      onValueChange={(next) => onChange(String(next))}
      className={`input ${className}`}
    />
  );
}

export function PasswordInput(props: TextProps) {
  const [shown, setShown] = useState(false);
  const Icon = shown ? EyeOff : Eye;
  return (
    <div className="input-with">
      <TextInput {...props} type={shown ? "text" : "password"} spellCheck={false} autoCapitalize="off" />
      <button type="button" className="icon-btn" aria-label={shown ? "Hide password" : "Show password"} onClick={() => setShown(!shown)}>
        <Icon size={17} aria-hidden />
      </button>
    </div>
  );
}

type AreaProps = Omit<ComponentProps<"textarea">, "onChange" | "value" | "ref"> & {
  value: string;
  onChange: (value: string) => void;
};

export function TextArea({ value, onChange, className = "", rows = 3, ...rest }: AreaProps) {
  return (
    <BaseField.Control
      render={<textarea {...rest} rows={rows} />}
      value={value}
      onValueChange={(next) => onChange(String(next))}
      className={`input area ${className}`}
    />
  );
}

/** A search box that reports after a short pause in typing, not with every key. */
export function SearchInput({ value, onChange, label, placeholder, delay = 250 }: {
  value: string;
  onChange: (value: string) => void;
  label: string;
  placeholder?: string;
  delay?: number;
}) {
  const [text, setText] = useState(value);
  const reported = useRef(value);
  const report = useRef(onChange);
  useEffect(() => {
    report.current = onChange;
  });
  useEffect(() => {
    if (value !== reported.current) {
      reported.current = value;
      setText(value);
    }
  }, [value]);
  useEffect(() => {
    if (text === reported.current) {
      return;
    }
    const timer = window.setTimeout(() => {
      reported.current = text;
      report.current(text);
    }, delay);
    return () => window.clearTimeout(timer);
  }, [text, delay]);
  return (
    <div className="search">
      <Search size={16} aria-hidden />
      <input type="search" className="input" aria-label={label} placeholder={placeholder ?? label} value={text}
        autoComplete="off" spellCheck={false} onChange={(event) => setText(event.target.value)} />
      {text ? (
        <button type="button" className="icon-btn" aria-label="Clear search" onClick={() => setText("")}><X size={15} aria-hidden /></button>
      ) : null}
    </div>
  );
}

export interface Option<T extends string> {
  value: T;
  label: string;
  hint?: string;
  icon?: LucideIcon;
}

interface ChoiceProps<T extends string> {
  value: T | null;
  onChange: (value: T) => void;
  options: Option<T>[];
  /** Needed when no Field around it gives it a name. */
  label?: string;
  placeholder?: string;
  disabled?: boolean;
  /** Put before the chosen value, so a filter explains itself: "Type: Ban". */
  prefix?: string;
}

export function Choice<T extends string>({ value, onChange, options, label, placeholder = "Choose", disabled, prefix }: ChoiceProps<T>) {
  return (
    <Select.Root
      items={options}
      value={value}
      onValueChange={(next) => next !== null && onChange(next as T)}
      disabled={disabled}
    >
      <Select.Trigger className="input choice" aria-label={label}>
        {prefix ? <span className="muted">{prefix}</span> : null}
        <span className="cut grow"><Select.Value placeholder={placeholder} /></span>
        <Select.Icon className="muted"><ChevronsUpDown size={15} aria-hidden /></Select.Icon>
      </Select.Trigger>
      <Select.Portal>
        <Select.Positioner className="layer" sideOffset={4} alignItemWithTrigger={false}>
          <Select.Popup className="popup menu">
            <Select.List>
              {options.map(({ value: one, label: name, hint, icon: Icon }) => (
                <Select.Item key={one} value={one} className="menu-item">
                  {Icon ? <Icon size={16} className="muted" aria-hidden /> : null}
                  <span className="grow">
                    <Select.ItemText>{name}</Select.ItemText>
                    {hint ? <span className="menu-hint">{hint}</span> : null}
                  </span>
                  <Select.ItemIndicator><Check size={15} aria-hidden /></Select.ItemIndicator>
                </Select.Item>
              ))}
            </Select.List>
          </Select.Popup>
        </Select.Positioner>
      </Select.Portal>
    </Select.Root>
  );
}

/** On or off, effective at once or with the form it is in. */
export function Toggle({ checked, onChange, label, hint, disabled }: {
  checked: boolean;
  onChange: (checked: boolean) => void;
  label: ReactNode;
  hint?: ReactNode;
  disabled?: boolean;
}) {
  const id = useId();
  return (
    <div className="toggle">
      <Switch.Root checked={checked} onCheckedChange={onChange} disabled={disabled} className="switch"
        aria-labelledby={id} aria-describedby={hint ? `${id}-hint` : undefined}>
        <Switch.Thumb className="switch-thumb" />
      </Switch.Root>
      <div className="grow">
        <span id={id} className="toggle-label" onClick={() => !disabled && onChange(!checked)}>{label}</span>
        {hint ? <p id={`${id}-hint`} className="field-hint">{hint}</p> : null}
      </div>
    </div>
  );
}

export function Tick({ checked, onChange, label, hint, disabled }: {
  checked: boolean;
  onChange: (checked: boolean) => void;
  label: ReactNode;
  hint?: ReactNode;
  disabled?: boolean;
}) {
  return (
    <label className="tick" data-disabled={disabled || undefined}>
      <Checkbox.Root checked={checked} onCheckedChange={onChange} disabled={disabled} className="tick-box">
        <Checkbox.Indicator className="tick-mark"><Check size={13} strokeWidth={3} aria-hidden /></Checkbox.Indicator>
      </Checkbox.Root>
      <span className="grow">
        <span>{label}</span>
        {hint ? <span className="field-hint">{hint}</span> : null}
      </span>
    </label>
  );
}

/** A few exclusive views next to each other; the marker slides to the chosen one. */
export function Segments<T extends string>({ value, onChange, options, label }: {
  value: T;
  onChange: (value: T) => void;
  options: { value: T; label: ReactNode; count?: number }[];
  label: string;
}) {
  const id = useId();
  return (
    <div className="segments" role="radiogroup" aria-label={label}>
      {options.map((option) => (
        <label key={option.value} className="segment" data-on={option.value === value || undefined}>
          <input type="radio" name={id} className="sr-only" checked={option.value === value} onChange={() => onChange(option.value)} />
          {option.value === value ? <m.span layoutId={id} className="segment-mark" transition={settle} aria-hidden /> : null}
          <span className="segment-text">
            {option.label}
            {option.count === undefined ? null : <span className="muted"> {option.count}</span>}
          </span>
        </label>
      ))}
    </div>
  );
}

/** Filters that can be combined: each one is on or off. */
export function Chips<T extends string>({ value, onChange, options, label }: {
  value: ReadonlySet<T>;
  onChange: (value: Set<T>) => void;
  options: { value: T; label: ReactNode; icon?: LucideIcon }[];
  label: string;
}) {
  const flip = (one: T) => {
    const next = new Set(value);
    if (!next.delete(one)) {
      next.add(one);
    }
    onChange(next);
  };
  return (
    <div className="line gap-1" role="group" aria-label={label}>
      {options.map(({ value: one, label: name, icon: Icon }) => (
        <button key={one} type="button" className="chip" aria-pressed={value.has(one)} onClick={() => flip(one)}>
          {Icon ? <Icon size={14} aria-hidden /> : null}
          {name}
        </button>
      ))}
    </div>
  );
}

/** Whole numbers. Empty means "not set"; what the field holds is only reported when it is a number in range. */
export function NumberInput({ value, onChange, min, max, label, unit }: {
  value: number | undefined;
  onChange: (value: number | undefined) => void;
  min: number;
  max: number;
  label?: string;
  unit?: string;
}) {
  return (
    <span className="number">
      <input type="number" inputMode="numeric" className="input" aria-label={label} min={min} max={max}
        value={value ?? ""} onChange={(event) => {
          const next = event.target.value === "" ? undefined : Math.trunc(Number(event.target.value));
          onChange(next === undefined || Number.isNaN(next) ? undefined : next);
        }} />
      {unit ? <span className="muted">{unit}</span> : null}
    </span>
  );
}

/** Lower edge of a long form: stays in view, and says what keeps it from being saved. */
export function SaveBar({ changed, problem, children }: { changed: boolean; problem?: string | null; children: ReactNode }) {
  return (
    <div className="save-bar" data-changed={changed || undefined}>
      <span className="grow" role="status">{problem ? <span className="tone-critical">{problem}</span> : <span className="muted">{changed ? "Not saved yet" : "No changes"}</span>}</span>
      {children}
    </div>
  );
}
