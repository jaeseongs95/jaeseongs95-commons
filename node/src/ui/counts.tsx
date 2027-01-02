// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// How many records stand how: as a filter of the list on the screen, or as links to the lists.
import { cx } from "./cx.js";
import { Link, useUi } from "./provider.js";
import { Status, type Tone } from "./status.js";

export interface Count {
  value: string;
  label: string;
  count: number;
  tone: Tone;
}

/** A count shows only its records, and pressing it again shows all. A value that no record has is left out. */
export function CountFilter({ label, counts, chosen, onChoose }: { label: string; counts: Count[]; chosen: string | null; onChoose: (value: string | null) => void }) {
  return (
    <fieldset aria-label={label} className="flex min-w-0 flex-wrap gap-2">
      {counts
        .filter((one) => one.count > 0)
        .map((one) => (
          <button
            key={one.value}
            type="button"
            aria-pressed={chosen === one.value}
            onClick={() => onChoose(chosen === one.value ? null : one.value)}
            className={cx("inline-flex min-h-8 touch:min-h-11 items-center gap-1.5 rounded-md border px-2.5 text-sm tabular-nums", chosen === one.value ? "border-accent bg-accent-soft" : "hover:bg-hover")}
          >
            <Status tone={one.tone}>{one.label}</Status>
            {one.count}
          </button>
        ))}
    </fieldset>
  );
}

/** The counts per value of one field, each leading to its list; `told` words a number, such as with its unit. */
export function CountLinks({ label, counts, told }: { label: string; counts: (Count & { href: string })[]; told: (count: number) => string }) {
  const { touch } = useUi();
  return (
    <ul aria-label={label} className="flex flex-wrap gap-2">
      {counts.map((one) => (
        <li key={one.value}>
          <Link href={one.href} className={cx("flex items-center gap-2 rounded-md border border-control bg-surface px-3 text-sm hover:bg-hover", touch ? "min-h-11" : "min-h-8")}>
            <Status tone={one.tone}>{one.label}</Status>
            <strong className="tabular-nums">{told(one.count)}</strong>
          </Link>
        </li>
      ))}
    </ul>
  );
}
