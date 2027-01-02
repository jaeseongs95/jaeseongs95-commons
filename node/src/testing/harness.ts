// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// Opens a page of an Inertia application as the browser does: from the data that the server put into the document, against a
// stand-in server. The application says how it is started and what its pages are.
import { HttpCancelledError, type HttpClient } from "@inertiajs/core";
import { http, router } from "@inertiajs/react";
import { act, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import type { Device } from "../core/types.js";

type Props = Record<string, unknown>;

export interface PageData {
  component: string;
  url: string;
  props: Props;
}

/** A page as the server writes it into the document or into an answer. */
export interface DocumentPage extends PageData {
  errors: Record<string, string>;
  version: string;
  clearHistory: boolean;
  encryptHistory: boolean;
}

/** What the page sent: a form is told by its fields, a repeated field as a list. */
export interface Sent {
  method: string;
  url: string;
  headers: Record<string, string>;
  form: Record<string, string | string[]>;
}

export type Answer = { status?: number; page?: PageData; body?: string; headers?: Record<string, string> };

export interface Opened {
  /** Every request that the page sent, in its order. */
  sent: Sent[];
  /** Says how the server answers from now on; without it a request gets the page that is open. */
  answer: (how: (request: Sent) => Answer | Promise<Answer>) => void;
  user: ReturnType<typeof userEvent.setup>;
  /** The server has given every answer that it was asked for, and the page has taken them. */
  answered: () => Promise<void>;
}

export interface HarnessOptions<App extends object> {
  /** The data of a page by its name; each call gives a copy of its own. */
  sample: (name: string) => PageData | Promise<PageData>;
  /** The `app` property that every page is told. */
  app: App;
  /**
   * Starts the application for the page that stands in the document, and returns what takes it away again. It runs inside
   * `act`.
   */
  start: (page: DocumentPage) => Promise<() => void>;
  /** The cookies that the application writes, which the next page would read. */
  cookies: readonly string[];
}

export interface OpenOptions<App extends object> {
  /** The device, which every page is told as `app.device`; else that of `app`, else the desktop. */
  device?: Device;
  /** Properties of the page that replace its own. */
  props?: Props;
  /** What every page is told, replacing parts of the `app` of the harness. */
  app?: Partial<App>;
  /** What the browser has kept in `localStorage` from before. */
  storage?: Record<string, string>;
}

export interface Harness<App extends object> {
  /** The page with the properties that the server adds to every page. */
  full: (page: PageData, info?: Partial<App>) => DocumentPage;
  /** Opens a page, given as the name of a sample or as its data. It takes the page of the last call down first. */
  openPage: (what: string | PageData, options?: OpenOptions<App>) => Promise<Opened>;
  closePage: () => void;
}

const VERSION = "test";

/** The visits of the page that have started and not finished yet. */
let visits = 0;
/** A page of this document was drawn, so the router, which starts once for a document, has started. */
let drawn = false;

/**
 * Gives the router the next page. A browser starts its router anew with each document; here it would stay on the page of the
 * last test, and what the next one changes on its own page, such as a secret that is shown once, would bring that page back.
 */
const handOver = ({ component, url, props }: DocumentPage) =>
  act(() => new Promise<void>((done) => router.replace({ component, url, props, onFinish: () => done() })));

function fieldsOf(data: unknown): Sent["form"] {
  const form: Sent["form"] = {};
  const entries =
    data instanceof FormData
      ? [...data.entries()].map(([name, value]): [string, string] => [name, String(value)])
      : [...new URLSearchParams(typeof data === "string" ? data : "")];
  for (const [name, value] of entries) {
    const before = form[name];
    form[name] = before === undefined ? value : [...(Array.isArray(before) ? before : [before]), value];
  }
  return form;
}

/** Makes the functions that open and close the pages of one application. */
export function pageHarness<App extends object>({ sample, app, start, cookies }: HarnessOptions<App>): Harness<App> {
  let stop: (() => void) | null = null;
  let unwatch: (() => void)[] = [];

  const full = (page: PageData, info: Partial<App> = {}): DocumentPage => ({
    errors: {},
    version: VERSION,
    clearHistory: false,
    encryptHistory: false,
    ...page,
    props: { errors: {}, ...page.props, app: { ...app, ...info } },
  });

  function closePage(): void {
    // the router lives as long as the document: a visit that is still on its way would put its page over that of the next test
    router.cancelAll();
    const end = stop;
    stop = null;
    if (end) act(end);
    for (const off of unwatch.splice(0)) off();
    visits = 0;
    document.body.replaceChildren();
    document.documentElement.removeAttribute("data-theme");
    document.documentElement.removeAttribute("data-device");
    localStorage.clear();
    sessionStorage.clear();
    for (const name of cookies) document.cookie = `${name}=; Path=/; Max-Age=0`;
  }

  async function openPage(what: string | PageData, options: OpenOptions<App> = {}): Promise<Opened> {
    closePage();
    for (const [key, value] of Object.entries(options.storage ?? {})) localStorage.setItem(key, value);
    const page = typeof what === "string" ? await sample(what) : what;
    const device = options.device ?? (options.app as { device?: Device } | undefined)?.device ?? "desktop";
    const info: Partial<App> = { ...options.app, ...({ device } as unknown as Partial<App>) };
    const shown = full({ ...page, props: { ...page.props, ...options.props } }, info);
    const sent: Sent[] = [];
    let how: (request: Sent) => Answer | Promise<Answer> = () => ({ page: shown });
    const answers: Promise<unknown>[] = [];
    http.setClient({
      request(config) {
        const response = reply(config);
        answers.push(response);
        return response;
      },
    });
    async function reply(config: Parameters<HttpClient["request"]>[0]) {
      const ready = await http.processRequest(config);
      // a request handler called it off: a browser sends nothing then
      if (ready.signal !== config.signal && ready.signal?.aborted) {
        throw new HttpCancelledError("the request was called off", ready.url);
      }
      const headers = Object.fromEntries(Object.entries(ready.headers ?? {}).map(([name, value]) => [name, String(value)]));
      const request = {
        method: ready.method.toUpperCase(),
        url: ready.url.replace(location.origin, ""),
        headers,
        form: fieldsOf(ready.data),
      };
      sent.push(request);
      const answer = await how(request);
      const body = answer.page ? JSON.stringify(full(answer.page, info)) : (answer.body ?? "");
      return http.processResponse({
        status: answer.status ?? 200,
        data: body,
        headers: { ...(answer.page && { "x-inertia": "true", "content-type": "application/json" }), ...answer.headers },
      });
    }
    window.history.replaceState(null, "", shown.url);
    const data = document.createElement("script");
    data.type = "application/json";
    data.dataset.page = "app";
    data.textContent = JSON.stringify(shown);
    const root = document.createElement("div");
    root.id = "app";
    document.body.replaceChildren(data, root);
    document.documentElement.dataset.device = device;
    if (drawn) await handOver(shown);
    unwatch = [router.on("start", () => void visits++), router.on("finish", () => void visits--)];
    await act(async () => {
      stop = await start(shown);
    });
    await waitFor(() => {
      if (root.childElementCount === 0) throw new Error(`the page ${page.component} shows nothing`);
    });
    // the router tells of the first page of a document only, and the page counts it among those it has shown
    if (drawn) {
      await act(async () => void document.dispatchEvent(new CustomEvent("inertia:navigate", { detail: { page: shown, type: "initial" } })));
    }
    drawn = true;
    const answered = () => act(async () => void (await Promise.allSettled(answers)));
    return { sent, answer: (next) => (how = next), user: userEvent.setup({ delay: null }), answered };
  }

  return { full, openPage, closePage };
}

/**
 * Every visit has ended and nothing is drawn as busy any more. A refusal is on the screen before its visit has ended, and until
 * then the form stays busy: what its way out does is only certain after this. `aria-busy` alone does not tell, as it can be
 * looked for before the form that was sent has been drawn as busy.
 */
export const settled = () =>
  waitFor(() => {
    if (visits > 0 || document.querySelector('[aria-busy="true"]')) throw new Error("the page is still busy");
  });

/** An answer of the server that the test gives when it is ready. */
export function held() {
  let release!: (reply: Answer) => void;
  const reply = new Promise<Answer>((resolve) => (release = resolve));
  return { reply, release };
}

/** The page with some of its properties replaced. */
export const withProps = (page: PageData, props: Props): PageData => ({ ...page, props: { ...page.props, ...props } });
