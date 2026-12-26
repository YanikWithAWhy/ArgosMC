import { Tabs as BaseTabs } from "@base-ui/react/tabs";
import type { ReactNode } from "react";
import { m, move } from "./motion";

/** Views of one thing. The line below the names slides to the chosen one. */
export function Tabs<T extends string>({ value, onChange, tabs, label, children }: {
  value: T;
  onChange: (value: T) => void;
  tabs: { value: T; label: string; count?: number }[];
  label: string;
  children: ReactNode;
}) {
  return (
    <BaseTabs.Root value={value} onValueChange={(next) => onChange(next as T)}>
      <div className="tabs-scroll">
        <BaseTabs.List className="tabs-list" aria-label={label}>
          {tabs.map((tab) => (
            <BaseTabs.Tab key={tab.value} value={tab.value} className="tab">
              {tab.label}{tab.count ? <span className="count">{tab.count}</span> : null}
            </BaseTabs.Tab>
          ))}
          <BaseTabs.Indicator className="tabs-line" />
        </BaseTabs.List>
      </div>
      <BaseTabs.Panel value={value} className="tab-panel" keepMounted={false}>
        <m.div key={value} initial={{ opacity: 0, y: 5 }} animate={{ opacity: 1, y: 0 }} transition={move}>{children}</m.div>
      </BaseTabs.Panel>
    </BaseTabs.Root>
  );
}
