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

// Both count characters as code points, so that no character of two units, such as an emoji, is cut apart.

/**
 * The beginning gives way where there is no room for the whole. The whole name is the title of the part, and a screen reader
 * reads both halves, which are the whole of it.
 */
export function MiddleTruncate({ text, keepEnd, longAfter, className }: Cut & { text: string; className?: string }) {
  const characters = [...text];
  if (characters.length <= longAfter) return <span className={cx("break-all", className)}>{text}</span>;
  const cut = Math.max(0, characters.length - keepEnd);
  return (
    <span className={cx("flex max-w-full min-w-0", className)} title={text}>
      <span className="truncate">{characters.slice(0, cut).join("")}</span>
      <span className="shrink-0 whitespace-pre">{characters.slice(cut).join("")}</span>
    </span>
  );
}

/** The same shortening for a place that takes a text only; such a place gives the way to the whole name elsewhere. */
export function shortName(name: string, { keepEnd, longAfter }: Cut): string {
  const characters = [...name];
  if (characters.length <= longAfter) return name;
  const start = characters.slice(0, Math.max(0, longAfter - keepEnd)).join("");
  return `${start}…${characters.slice(Math.max(0, characters.length - keepEnd)).join("")}`;
}
