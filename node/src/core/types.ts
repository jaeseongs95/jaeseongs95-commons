// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

export type Device = "phone" | "tablet" | "desktop";

/** What a refused form adds to its page. */
export interface Refusal {
  formErrorDetail?: string | null;
  formErrorCode?: string | null;
  formOutdated?: boolean;
  /** Where what the refusal is about can be read. */
  formRefusalLink?: string;
  fieldErrors?: Record<string, string>;
  firstErrorField?: string;
}

/** What the page after a saved form says once. */
export interface Flash {
  flashKey?: string | null;
  flashArgs?: unknown[] | null;
  flashWarningKey?: string | null;
  flashWarningArgs?: unknown[] | null;
}

/** The properties that every page has; what `app` holds is the application's. */
export interface BaseProps extends Refusal, Flash {
  app: object;
  errors: Record<string, string>;
  [name: string]: unknown;
}

/** Where a page of a list stands among the others. */
export interface Paging {
  number: number;
  limit: number;
  /** The first page, null where the address of this page holds no position. */
  firstHref: string | null;
  previousHref: string | null;
  nextHref: string | null;
}
