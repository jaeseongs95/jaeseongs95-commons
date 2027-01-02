// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// A choice of several: many of them are opened on request and found by name, so that the form is not screens long.
import { t } from "../core/i18n.js";
import { useChoiceSearch } from "./choice-search.js";
import { Choice } from "./field.js";
import { Disclosure, NoMatch } from "./layout.js";

/** More choices than this are opened on request. */
const MANY = 8;

export function CheckList({
  options,
  checked,
  name,
  label,
  summary,
  onToggle,
}: {
  options: { value: string; label: string }[];
  checked: readonly string[];
  /** The name of the boxes in the form. */
  name: string;
  /** What the choices are, for the name of their search. */
  label: string;
  /** What the closed list says, such as how many are chosen. */
  summary: (chosen: number) => string;
  onToggle: (value: string, on: boolean) => void;
}) {
  const { wanted, input, reset } = useChoiceSearch(`${label} ${t("ui.findByName")}`, { placeholder: t("ui.findByName"), type: "search" });
  const many = options.length > MANY;
  const found = many ? options.filter((option) => option.label.toLowerCase().includes(wanted)) : options;
  const boxes = (
    <div className={many ? "grid grid-cols-1 gap-x-4 sm:grid-cols-2" : "grid grid-cols-2 gap-x-4"}>
      {found.map((option) => (
        <Choice
          key={option.value}
          className="min-w-0"
          label={
            <span className="line-clamp-2 break-all" title={option.label}>
              {option.label}
            </span>
          }
          name={name}
          value={option.value}
          checked={checked.includes(option.value)}
          onChange={(event) => onToggle(option.value, event.target.checked)}
        />
      ))}
    </div>
  );
  if (!many) return boxes;
  // closed, and without a scroll of its own: a box that scrolled inside a form that scrolls was two scrolls in one
  return (
    <Disclosure plain title={summary(checked.length)}>
      <div className="space-y-2">
        {input}
        {found.length === 0 && <NoMatch onReset={reset} />}
        {boxes}
      </div>
    </Disclosure>
  );
}
