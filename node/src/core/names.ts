// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// How a record is named where the server keeps two names for it or only a generated number.
import { locale } from "./i18n.js";

/** The name in the language of the loaded texts, the other one where that is missing, else `fallback`. */
export function localName(nameKo: string | null, nameEn: string | null, fallback = ""): string {
  return (locale() === "ko" ? nameKo || nameEn : nameEn || nameKo) || fallback;
}

/** A number that was generated and tells a reader nothing: hex digits and dashes, also after a short prefix such as "ct_". */
const GENERATED_ID = /^([a-z]+_)?[0-9a-f-]{16,}$/i;

/** The start of a generated number, which tells numbers apart without the whole that nobody reads; a typed name stays whole. */
export const shortId = (id: string): string => (GENERATED_ID.test(id) ? id.slice(0, 8) : id);
