// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// The search, the one choice and the order that narrow a list which the server sends whole.
import { type ReactNode, type RefObject, useState } from "react";
import { t } from "../core/i18n.js";
import { cx } from "../ui/cx.js";
import { type Option, Select } from "../ui/field.js";
import { NoMatch } from "../ui/layout.js";
import { useOwnRows, usePageRows } from "../ui/more.js";
import { SelectPill } from "./bar-filters.js";
import { SearchBox } from "./controls.js";
import { anyOption, chosenOf } from "./filters.js";
import { useKit } from "./kit.js";

export interface Narrowing<T> {
  /** What the search looks in. */
  text: (row: T) => string;
  /** A list of this many rows is narrowed; a shorter one is read whole. */
  searchFrom: number;
  /** Says what can be typed. */
  searchLabel: string;
  /** The choice beside the search, such as the state of the row; `anyLabel` names the choice of all of them. */
  choice?: { label: string; of: (row: T) => string; options: Option[]; anyLabel?: string };
  /** The orders that can be chosen; the first one is that of the list while nothing is chosen. */
  order?: { label: string; options: (Option & { compare: (a: T, b: T) => number })[] };
  /** The rows of one page of the list, when not the usual number. */
  rowsPerPage?: number;
  /** The list stands on a page of its own, and takes the rows that the person chose: it is given one page of them, and the pager. */
  whole?: boolean;
  /** Says how many rows there are beside the search. */
  showCount: boolean;
}

export interface Narrowed<T> {
  /** The rows that pass, in their order; one page of them when the list is `whole`. */
  rows: T[];
  /** The search, the choices and the count; null where the list is short. */
  bar: ReactNode;
  /** The search alone, for a page that places the choices itself; null where the list is short. */
  search: ReactNode;
  /** What an empty list says when the narrowing emptied it. */
  none: ReactNode;
  /** The box around the list and its pager, when the list is `whole`. */
  box: RefObject<HTMLDivElement | null>;
  more: ReactNode;
  /** Starts a list at its first page again when what it shows changes. */
  key: string;
  narrowed: boolean;
}

export function useNarrowed<T>(all: T[], { text, searchFrom, searchLabel, choice, order, rowsPerPage, whole, showCount }: Narrowing<T>): Narrowed<T> {
  const usual = usePageRows().size;
  const { sheet } = useKit();
  const [query, setQuery] = useState("");
  const [chosen, setChosen] = useState<string[]>([]);
  const [sorted, setSorted] = useState(order?.options[0]?.value ?? "");
  const needle = query.trim().toLowerCase();
  const narrowed = needle !== "" || chosen.length > 0;
  const passing = all.filter(
    (row) => (needle === "" || text(row).toLowerCase().includes(needle)) && (chosen.length === 0 || (!!choice && chosen.includes(choice.of(row)))),
  );
  const compare = order?.options.find((one) => one.value === sorted)?.compare;
  const rows = compare ? passing.toSorted(compare) : passing;
  const pages = useOwnRows(rows);
  const paged = whole ? !!pages.more : rows.length > (rowsPerPage ?? usual) + 2;
  const shown = all.length >= searchFrom;
  const search = shown ? (
    <SearchBox live label={searchLabel} value={query} onSearch={setQuery} className="w-64 max-w-full max-sm:w-auto max-sm:min-w-40 max-sm:flex-1" />
  ) : null;
  const bar = shown ? (
    <div className="flex flex-wrap items-center gap-2">
      {search}
      {choice && (
        <SelectPill
          atOnce
          filter={{
            type: "select",
            multiple: true,
            name: "shown",
            label: choice.label,
            value: chosen,
            options: [choice.anyLabel ? { value: "", label: choice.anyLabel } : anyOption(), ...choice.options],
          }}
          open={({ shown }) => setChosen(chosenOf(shown as string[]))}
        />
      )}
      {order && (
        <Select
          aria-label={order.label}
          className={cx(sheet ? "min-w-0 flex-1 basis-36" : "w-44")}
          value={sorted}
          onChange={(event) => setSorted(event.target.value)}
          options={order.options.map(({ value, label }) => ({ value, label }))}
        />
      )}
      {/* a list with pages has its count below it */}
      {showCount && <output className={paged ? "sr-only" : "text-sm text-muted"}>{t("common.rowCount", rows.length)}</output>}
    </div>
  ) : null;
  const none = narrowed ? (
    <NoMatch
      onReset={() => {
        setQuery("");
        setChosen([]);
      }}
    />
  ) : null;
  return {
    rows: whole ? pages.shown : rows,
    bar,
    search,
    none,
    box: pages.box,
    more: whole ? pages.more : null,
    key: `${chosen.join()}/${needle}/${sorted}`,
    narrowed,
  };
}
