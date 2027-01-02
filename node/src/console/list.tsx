// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// What the lists of records have in common: why one is empty, its order on a phone and the choices of its filters.
import { ArrowUpDown } from "lucide-react";
import { t } from "../core/i18n.js";
import { sortAsAsked, useAsked } from "../inertia/asked.js";
import { Button, ButtonLink } from "../ui/button.js";
import type { Option } from "../ui/field.js";
import { Empty } from "../ui/layout.js";
import { Menu } from "../ui/menu.js";
import { anyOption, chosenOf } from "./filters.js";
import { type Column, type Filter, useKit } from "./kit.js";

/** How a list is sorted by one of its columns, and the link that sorts it so; as `Column.sort`. */
export type ListSort = NonNullable<Column<never>["sort"]>;

/**
 * The order of a list on a phone, which has no column headers to press. Every item says the order it gives: the link of the date
 * that sorts the list now turns it around, the link of another one starts with the newest.
 */
export function SortMenu({ sorts }: { sorts: { name: string; sort: ListSort | undefined }[] }) {
  const { device } = useKit();
  useAsked();
  const known = sorts.filter((one): one is { name: string; sort: ListSort } => !!one.sort);
  if (device !== "phone" || known.length === 0) return null;
  const now = known.find((one) => one.sort.ariaSort);
  const told = now ? t(now.sort.ariaSort === "ascending" ? "sort.now.oldest" : "sort.now.newest", now.name) : t("sort.label");
  return (
    <Menu
      label={told}
      // the order of the list is read on its button, not only heard
      trigger={
        <Button icon={<ArrowUpDown />} aria-label={told}>
          <span className="max-w-48">{told}</span>
        </Button>
      }
      actions={known.map(({ name, sort }) => ({
        label: t(sort.ariaSort === "descending" ? "sort.oldest" : "sort.newest", name),
        href: sortAsAsked(sort.href),
        keep: true,
      }))}
    />
  );
}

/** Why a list has no rows: nothing was recorded yet, or the filters let nothing through. */
export const EmptyList = ({ filtered, resetHref }: { filtered: boolean; resetHref: string }) =>
  filtered ? (
    <Empty title={t("common.noMatch")} action={<ButtonLink href={resetHref}>{t("common.resetFilters")}</ButtonLink>} />
  ) : (
    <Empty title={t("common.noRows")} />
  );

/** The options of a filter over the values that the records have. The address may name another one; it stays visible. */
export function choicesOf(values: string[], value: string | string[] | null, name: (value: string) => string = (one) => one): Option[] {
  const all = [...values, ...chosenOf(value).filter((one) => !values.includes(one))];
  return [anyOption(), ...all.map((one) => ({ value: one, label: name(one) }))];
}

/**
 * A filter by name over things that have ids, such as the authors of records: nobody knows an id by heart. Those that have the
 * same name are told apart by what `distinct` says of their ids. The address may name another one; it stays visible, because it
 * narrows the list.
 */
export function nameFilter(
  name: string,
  label: string,
  value: string[] | null,
  ids: string[],
  nameOf: (id: string) => string,
  distinct: (id: string) => string,
): Filter {
  const all = [...ids, ...chosenOf(value).filter((id) => !ids.includes(id))];
  const named = all.map((id) => ({ value: id, label: nameOf(id) }));
  const options = named
    .map((one) =>
      named.filter((other) => other.label === one.label).length > 1 ? { ...one, label: `${one.label} (${distinct(one.value)})` } : one,
    )
    .toSorted((a, b) => a.label.localeCompare(b.label));
  return { type: "select", multiple: true, name, label, value, options: [anyOption(), ...options] };
}
