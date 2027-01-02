// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

const UNITS: [string, number][] = [["d", 86400], ["h", 3600], ["m", 60], ["s", 1]];

/** A duration of the server (PT168H) in the short form that the settings are typed in (7d). */
export function shortDuration(iso: string): string {
  const parts = /^PT(?:(\d+)H)?(?:(\d+)M)?(?:(\d+)(?:\.\d+)?S)?$/.exec(iso);
  if (!parts) return iso;
  const seconds = Number(parts[1] ?? 0) * 3600 + Number(parts[2] ?? 0) * 60 + Number(parts[3] ?? 0);
  const [unit, size] = UNITS.find(([, length]) => seconds > 0 && seconds % length === 0) ?? ["s", 1];
  return `${seconds / size}${unit}`;
}

/** The same duration in words, for reading; `words` gives those of an amount of a unit ("s", "m", "h" or "d"). */
export function wordedDuration(iso: string, words: (unit: string, amount: number) => string): string {
  const short = /^(\d+)([dhms])$/.exec(shortDuration(iso));
  return short ? words(short[2]!, Number(short[1])) : iso;
}
