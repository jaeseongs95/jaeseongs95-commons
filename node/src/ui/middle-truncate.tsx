// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// A long name that keeps its beginning and its end: the end is what tells the names of one series apart.
import { cx } from "./cx.js";

export interface Cut {
  /** How much of the end always stays. */
  keepEnd: number;
  /** A name of up to this many characters is shown as it is. */
  longAfter: number;
}

/**
 * The beginning gives way where there is no room for the whole. The whole name is the title of the part, and a screen reader
 * reads both halves, which are the whole of it.
 */
export function MiddleTruncate({ text, keepEnd, longAfter, className }: Cut & { text: string; className?: string }) {
  if (text.length <= longAfter) return <span className={cx("break-all", className)}>{text}</span>;
  const cut = Math.max(0, text.length - keepEnd);
  return (
    <span className={cx("flex max-w-full min-w-0", className)} title={text}>
      <span className="truncate">{text.slice(0, cut)}</span>
      <span className="shrink-0 whitespace-pre">{text.slice(cut)}</span>
    </span>
  );
}

/** The same shortening for a place that takes a text only; such a place gives the way to the whole name elsewhere. */
export const shortName = (name: string, { keepEnd, longAfter }: Cut): string =>
  name.length <= longAfter ? name : `${name.slice(0, Math.max(0, longAfter - keepEnd))}…${name.slice(Math.max(0, name.length - keepEnd))}`;
