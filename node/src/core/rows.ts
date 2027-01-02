// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// The rows of one page of a list: what the person chose last, or as many as the window shows without scrolling. A cookie tells
// the server this number, so that the first answer for a list has it: "50" for a chosen one, "fit-25" for one of the window.

export interface RowOptions {
  /** The cookie that the server reads for a list whose address gives no size. */
  cookie: string;
  /** The page sizes of a list, which the server offers too; not empty. */
  sizes: readonly number[];
}

export interface RowStore {
  readonly sizes: readonly number[];
  /** The number of rows that the person chose, or null while they have chosen none. */
  chosenRows: () => number | null;
  chooseRows: (rows: number) => void;
  /**
   * Tells the server the rows of the next lists: those that the person chose, or else `fitting`, those that the window showed,
   * marked as such, because a list of results takes no more of them than its own.
   * With neither, what the server was told last stays.
   */
  rememberRows: (fitting: number | null) => void;
}

/** The longest that browsers keep a cookie: 400 days, in seconds. */
const COOKIE_SECONDS = 400 * 24 * 60 * 60;
/** The room under the last row for the pager and the margin of the page, in pixels. */
const BELOW = 80;

/** The chosen number of rows, kept under `storageKey`. One store is made for a key. */
export function rowStore(storageKey: string, { cookie, sizes }: RowOptions): RowStore {
  if (sizes.length === 0) throw new RangeError("a list needs at least one page size");
  /** What the storage did not take; it holds as long as the page does. */
  let unsaved: number | null = null;

  function chosenRows(): number | null {
    if (unsaved !== null) return unsaved;
    try {
      const rows = Number(localStorage.getItem(storageKey));
      return sizes.includes(rows) ? rows : null;
    } catch (failure) {
      console.error("the chosen number of rows could not be read", failure); // the storage is blocked
      return null;
    }
  }

  function rememberRows(fitting: number | null): void {
    const rows = chosenRows() ?? (fitting === null ? null : `fit-${fitting}`);
    if (rows === null) return;
    const secure = location.protocol === "https:" ? "; Secure" : "";
    document.cookie = `${cookie}=${rows}; Path=/; Max-Age=${COOKIE_SECONDS}; SameSite=Lax${secure}`;
  }

  return {
    sizes,
    chosenRows,
    chooseRows(rows) {
      try {
        localStorage.setItem(storageKey, String(rows));
        unsaved = null;
      } catch (failure) {
        console.error("the chosen number of rows could not be kept", failure); // the choice then lasts as long as the page
        unsaved = rows;
      }
      rememberRows(null);
    },
    rememberRows,
  };
}

/**
 * The largest of `sizes`, up to `most`, whose rows the window shows below the head of `list`; the smallest size when none
 * fits. Null where the list is not laid out, such as in a closed tab: nothing can be told then.
 */
export function fittingRows(list: Element | null | undefined, sizes: readonly number[], most: number): number | null {
  const row = list?.querySelector("tbody tr, :scope > li");
  const box = row?.getBoundingClientRect();
  if (!box?.height) return null;
  const rows = Math.floor((window.innerHeight - box.top - window.scrollY - BELOW) / box.height);
  return sizes.filter((size) => size <= Math.min(rows, most)).at(-1) ?? Math.min(...sizes);
}
