// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// What the application around the console gives it, and the console that runs in the document now. The router of Inertia is one
// for a document, so there is one console at a time.
import type { ColumnStore } from "../core/columns.js";
import type { RowOptions, RowStore } from "../core/rows.js";
import type { ThemeStore } from "../core/theme.js";
import type { BaseProps, Device } from "../core/types.js";

/** The page that the server put into the document. */
export interface FirstPage {
  component: string;
  url: string;
  version?: string | null;
  props: BaseProps;
}

/** What the server tells every page, read out of the properties of the application. */
export interface Shell {
  /** The pages are those of the console; a setup page is not. */
  console: boolean;
  signedIn: boolean;
  /** The signed-in one whose records may stay on the disk of this browser. */
  owner: boolean;
  /** The answer may be kept, to be shown again before the server has answered for it. */
  keep: boolean;
  locale: string;
  device: Device;
  /** The token against forged requests, or null where the server asks for none. */
  csrf: string | null;
  /** The last attempt used up the confirmation of the sign-in. */
  reauthSpent: boolean;
  /** The key of the text that tells why the confirmation of the sign-in failed. */
  reauthErrorKey: string | null;
  /**
   * The part of what every answer makes anew that is kept with a page, such as the names that stand in it; it is put back over
   * that of the page on the screen.
   */
  keptAlong: object;
}

/** The code of the pages of the application, see `pageCode`. */
export interface PageCode {
  /** Whether the code of the page is here, so that a kept one can be drawn at once. */
  isLoaded: (name: string, device: Device) => boolean;
  load: (name: string, device: Device) => Promise<unknown>;
  /** The names of all pages of a device. */
  names: (device: Device) => string[];
  /** Forgets what is loaded, as a new document has. */
  forget: () => void;
}

/** Every value of the application; each one is required. */
export interface ConsoleOptions {
  /** The prefix of the keys of the browser's storage: `<storage>.theme`, `.columns.<name>`, `.rows` and `.reloaded`. */
  storage: string;
  /** The database of the kept pages, which also names the channel between the tabs, and how many and how long pages are kept. */
  pages: { database: string; kept: number; maxAgeMs: number };
  /** The headers of the requests: the check of the shown page, a request that is not to be sent, the page of a form, the token. */
  headers: { check: string; unsent: string; page: string; csrf: string };
  rows: RowOptions;
  session: {
    signInPath: string;
    signOutPath: string;
    /** The paths of forms after which the sign-in page is the right answer. */
    endsWith: RegExp;
    /** Whether a 401 of a request beside the pages leaves the person signed in. */
    staysSignedIn: (status: number, body: string) => boolean;
  };
  /** Whether asking for the address starts or costs something, so that it is never fetched before the person asks. */
  startsSomething: (address: string) => boolean;
  /** The properties that the server makes anew for every answer; a difference in these alone is none of the page. */
  volatileProps: ReadonlySet<string>;
  /** The parameters of an address that say which page of a list is shown. */
  placeParameters: readonly string[];
  /** Whether a hidden field of a form says which version of a record was seen, which stays as it was when the form was filled. */
  seenFields: (name: string) => boolean;
  /** Reads what every page is told out of its properties. */
  shell: (props: object) => Shell;
  code: PageCode;
  /** Runs when the sign-in ends, to forget what the application keeps in the browser for the signed-in person. */
  onSessionEnd: () => void;
  /** The names of the pages of the server that ask for a sign-in and that tell an error. */
  pageNames: { signIn: string; error: string };
}

/** The stores of the console, made from its options. */
export interface ConsoleStores {
  theme: ThemeStore;
  columns: ColumnStore;
  rows: RowStore;
}

export interface Running {
  options: ConsoleOptions;
  stores: ConsoleStores;
}

let present: Running | null = null;

export const running = (): Running | null => present;

export function setRunning(next: Running | null): void {
  present = next;
}

export function current(): Running {
  if (!present) throw new Error("the console has not been started (startConsole)");
  return present;
}

/** The stores of the running console, such as the rows that a `UiProvider` is given. */
export const consoleStores = (): ConsoleStores => current().stores;
