// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

export type Query = Record<string, string | number | boolean | string[] | null | undefined>;

/** An address with its parameters, the empty ones left out; a list is written as one parameter for each of its values. */
export function href(path: string, query: Query = {}): string {
  const parameters = new URLSearchParams();
  for (const [name, value] of Object.entries(query)) {
    for (const one of Array.isArray(value) ? value : [value]) {
      if (one !== null && one !== undefined && one !== "" && one !== false) parameters.append(name, String(one));
    }
  }
  const text = parameters.toString();
  return text ? `${path}?${text}` : path;
}

/** Only http and https addresses become links; anything else stays text. */
export const isHttp = (address: string | null | undefined): address is string =>
  !!address && /^https?:\/\/[^\s]+$/i.test(address);
