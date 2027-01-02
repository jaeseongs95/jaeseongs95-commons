// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

/** The fields of a form as the server reads them: form encoded, a list as repeated fields, nothing as an empty text. */
export function formEncoded(data: Record<string, unknown>): string {
  const fields = new URLSearchParams();
  for (const [name, value] of Object.entries(data)) {
    for (const one of Array.isArray(value) ? value : [value]) {
      fields.append(name, one === null || one === undefined ? "" : String(one));
    }
  }
  return fields.toString();
}
