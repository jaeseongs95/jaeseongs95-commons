// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// A neutral sample console, opened as a browser opens one: from the page in the document, against a stand-in server.
import { HttpCancelledError, type HttpClient, type VisitOptions } from "@inertiajs/core";
import { createInertiaApp, http, router, usePage } from "@inertiajs/react";
import { act, createEvent, fireEvent, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { type ComponentType, type ReactNode, useLayoutEffect, useState } from "react";
import { createRoot } from "react-dom/client";
import { takeFocusBack, usePageState } from "../src/core/page-state.js";
import { useConfirm } from "../src/inertia/confirm.js";
import { Form, usePageForm } from "../src/inertia/form.js";
import { Link } from "../src/inertia/link.js";
import { useOnce } from "../src/inertia/once.js";
import { pageCode, type Pages } from "../src/inertia/page-code.js";
import { keptVisit } from "../src/inertia/page-visits.js";
import { useStatusPoll } from "../src/inertia/poll.js";
import { useProps } from "../src/inertia/props.js";
import { type ReauthPaths, StepUp } from "../src/inertia/reauth.js";
import { PageRefusal } from "../src/inertia/refusal.js";
import { type ConsoleOptions, consoleStores, type FirstPage, type Shell } from "../src/inertia/running.js";
import { SaveAnswer } from "../src/inertia/save-answer.js";
import { useShallowTab } from "../src/inertia/shallow-tab.js";
import { NotChecked, SessionExpired } from "../src/inertia/standing.js";
import { startConsole } from "../src/inertia/start.js";
import { RequestTrouble } from "../src/inertia/trouble.js";
import { TypedConfirm } from "../src/inertia/typed-confirm.js";
import { Dialog } from "../src/ui/dialog.js";
import { Field, Input } from "../src/ui/field.js";
import { Parts } from "../src/ui/parts.js";
import { UiProvider } from "../src/ui/provider.js";
import { texts } from "./texts.js";

type Props = Record<string, unknown>;
export interface PageData {
  component: string;
  url: string;
  props: Props;
}

export const APP = {
  console: true,
  signedIn: true,
  owner: true,
  keep: true as boolean | undefined,
  locale: "en",
  device: "desktop" as const,
  csrf: null as string | null,
  reauthSpent: false,
  reauthErrorKey: null as string | null,
  names: [] as string[],
};
export type App = typeof APP;

export const KEPT = 10;
export const MAX_AGE = 12 * 60 * 60 * 1000;
export const ROWS_COOKIE = "SAMPLE_ROWS";
export const PATHS: ReauthPaths = { token: "/reauth/token", passkeyOptions: "/reauth/options", passkeyVerify: "/reauth/verify", oidc: "/reauth/oidc" };

/** How often the console told that the sign-in ended, and what the typed removal closed, since the page was opened. */
export const told = { ended: 0, removed: 0 };

export function shellOf(props: object): Shell {
  const app = (props as { app: App }).app;
  return { ...app, keep: app.keep === true, keptAlong: { names: app.names } };
}

const menu = (
  <nav aria-label="menu">
    <Link href="/tasks">Tasks</Link>
    <Link href="/files">Files</Link>
    <Link href="/notes">Notes</Link>
    <Link href="/reauth">Confirm</Link>
  </nav>
);

function Frame({ children }: { children: ReactNode }) {
  const { standing, drawn } = usePageState();
  useLayoutEffect(takeFocusBack, [standing, drawn]);
  if (standing === "expired") return <SessionExpired />;
  return (
    <>
      {menu}
      <NotChecked />
      <main id="main" tabIndex={-1} key={drawn}>
        <PageRefusal />
        {children}
      </main>
    </>
  );
}

function Tasks() {
  const { rows = [] } = useProps<{ rows?: string[] }>();
  return (
    <>
      <h1>Tasks</h1>
      <search>
        <form
          onSubmit={(event) => {
            event.preventDefault();
            router.get("/tasks", { q: String(new FormData(event.currentTarget).get("q")) }, { preserveState: true });
          }}
        >
          <input name="q" aria-label="Find in list" />
        </form>
      </search>
      <ul>
        {rows.map((row) => (
          <li key={row}>{row}</li>
        ))}
      </ul>
    </>
  );
}

function Files() {
  const { limit = 0, shown = "" } = useProps<{ limit?: number; shown?: string }>();
  const [open, setOpen] = useState(false);
  const saved = usePageForm("/files/limit", { limit: String(limit) }, { hidden: { shown } });
  const policy = usePageForm("/files/policy", { value: "1" }, { hidden: { shown }, onSaved: () => setOpen(false) });
  return (
    <>
      <h1>Files</h1>
      <Form form={saved} save="Save">
        <Field label="Limit">{(control) => <Input {...control} {...saved.bind("limit")} />}</Field>
      </Form>
      <button type="button" onClick={() => setOpen(true)}>
        Change
      </button>
      <Dialog open={open} onClose={() => setOpen(false)} title="Policy">
        <Form form={policy} save="Save policy">
          <Field label="Value">{(control) => <Input {...control} {...policy.bind("value")} type="number" />}</Field>
        </Form>
      </Dialog>
    </>
  );
}

function Secret() {
  const { value, forget } = useOnce<string>("secret");
  return (
    <>
      <h1>Secret</h1>
      <p>in the page: {String(usePage().props.secret)}</p>
      {value && <p>shown: {value}</p>}
      <button type="button" onClick={forget}>
        Done
      </button>
    </>
  );
}

function Tabbed() {
  const { tab = "a" } = useProps<{ tab?: string }>();
  const show = useShallowTab();
  return (
    <>
      <h1>Tabbed</h1>
      <p>open tab: {tab}</p>
      <button type="button" onClick={() => show({ href: "/tabbed?tab=b", parameters: { tab: "b" }, changes: () => ({ tab: "b" }) })}>
        Show b
      </button>
      <Parts
        parts={[
          { key: "one", title: "One", content: <p>first part</p> },
          { key: "two", title: "Two", content: <p>second part</p> },
        ]}
      />
    </>
  );
}

function Remove() {
  return (
    <>
      <h1>Remove</h1>
      <TypedConfirm action="/remove" hidden={{ id: "7" }} field="confirm" label="Name" nameHint="Type" expected="sample" save="Remove" onClose={() => (told.removed += 1)}>
        <p>Everything of it goes.</p>
      </TypedConfirm>
    </>
  );
}

function Settings() {
  const { saved, name = "first" } = useProps<{ saved?: boolean | null; name?: string }>();
  const form = usePageForm("/settings", { name });
  return (
    <>
      <h1>Settings</h1>
      <SaveAnswer saved={saved} text="Saved.">
        <Form form={form} save="Save">
          <Field label="Name" error={form.error("name")}>
            {(control) => <Input {...control} {...form.bind("name")} />}
          </Field>
        </Form>
      </SaveAnswer>
    </>
  );
}

function Update() {
  const { state = "IDLE", version = "1" } = useProps<{ state?: string; version?: string }>();
  const trouble = useStatusPoll("/status", { state, version }, ["WORKING"], {
    restarting: "restarting",
    failed: (status) => `failed ${status}`,
  });
  return (
    <>
      <h1>Update</h1>
      <p>{trouble ?? "working"}</p>
    </>
  );
}

function Sensitive() {
  const { ask, dialog } = useConfirm();
  return (
    <>
      <h1>Sensitive</h1>
      <button type="button" onClick={() => ask({ title: "Revoke key", body: "It stops working.", submit: "Revoke", action: "/revoke", sensitive: PATHS })}>
        Ask
      </button>
      {dialog}
      <StepUp paths={PATHS}>
        <p>behind the confirmation</p>
      </StepUp>
    </>
  );
}

const plain = (heading: string) => () => <h1>{heading}</h1>;

const COMPONENTS: Record<string, ComponentType> = {
  tasks: Tasks,
  files: Files,
  notes: plain("Notes"),
  secret: Secret,
  tabbed: Tabbed,
  remove: Remove,
  settings: Settings,
  update: Update,
  sensitive: Sensitive,
  "sign-in": plain("Sign in"),
  error: plain("Error"),
};
const PAGES: Pages = Object.fromEntries(Object.entries(COMPONENTS).map(([name, page]) => [`./shared/${name}.tsx`, async () => ({ default: page })]));

const SAMPLES: Record<string, PageData> = {
  tasks: { component: "tasks", url: "/tasks", props: { rows: ["first task", "second task"] } },
  files: { component: "files", url: "/files", props: { limit: 100, shown: "v1" } },
  notes: { component: "notes", url: "/notes", props: {} },
  secret: { component: "secret", url: "/secret", props: { secret: "abc" } },
  tabbed: { component: "tabbed", url: "/tabbed", props: { tab: "a" } },
  remove: { component: "remove", url: "/remove", props: {} },
  settings: { component: "settings", url: "/settings", props: {} },
  update: { component: "update", url: "/update", props: { state: "WORKING", version: "1" } },
  sensitive: { component: "sensitive", url: "/sensitive", props: { stepUpMethod: "token", stepUpVerified: false, returnTo: "/sensitive" } },
  signIn: { component: "sign-in", url: "/login", props: {} },
};

/** The data of a sample page; each call gives a copy of its own. */
export function sample(name: string): PageData {
  const page = SAMPLES[name];
  if (!page) throw new Error(`there is no sample of the page ${name}`);
  return structuredClone(page);
}

/** The page with some of its properties replaced. */
export const withProps = (page: PageData, props: Props): PageData => ({ ...page, props: { ...page.props, ...props } });

const code = () => pageCode(PAGES, { layout: Frame });

export const sampleOptions = (): ConsoleOptions => ({
  storage: "sample",
  pages: { database: "sample-pages", kept: KEPT, maxAgeMs: MAX_AGE },
  headers: { check: "X-Sample-Check", unsent: "X-Sample-Unsent", page: "X-Sample-Page", csrf: "X-CSRF-TOKEN" },
  rows: { cookie: ROWS_COOKIE, sizes: [10, 25, 50] },
  session: {
    signInPath: "/login",
    signOutPath: "/logout",
    endsWith: /^\/logout/,
    staysSignedIn: (_, body) => body.includes("PASSKEY_NOT_ACCEPTED"),
  },
  startsSomething: (address) => /^\/(logout|reauth)/.test(address),
  volatileProps: new Set(["app", "operationKey", "now"]),
  placeParameters: ["after", "before"],
  seenFields: (name) => name === "shown",
  shell: shellOf,
  code: code(),
  onSessionEnd: () => void (told.ended += 1),
  pageNames: { signIn: "sign-in", error: "error" },
});

/** What the page sent: a form is told by its fields. */
export interface Sent {
  method: string;
  url: string;
  headers: Record<string, string>;
  form: Record<string, string>;
}
export type Answer = { status?: number; page?: PageData; body?: string; headers?: Record<string, string> };

const VERSION = "test";
let stop: (() => void) | null = null;
let visits = 0;
let unwatch: (() => void)[] = [];
/** A page of this file was drawn, so the router, which starts once for a document, has started. */
let drawn = false;

/** The page as the server writes it into the document or into an answer. */
export const full = (page: PageData, info: Partial<App> = {}) => ({
  errors: {},
  version: VERSION,
  clearHistory: false,
  encryptHistory: false,
  ...page,
  props: { errors: {}, ...page.props, app: { ...APP, ...info } },
});

export interface Opened {
  sent: Sent[];
  answer: (how: (request: Sent) => Answer | Promise<Answer>) => void;
  user: ReturnType<typeof userEvent.setup>;
  /** The server has given every answer that it was asked for, and the page has taken them. */
  answered: () => Promise<void>;
}

/** Pages of their own with a frame of their own, in place of the sample pages: those of the tests of the console parts. */
export interface Site {
  screens: Record<string, ComponentType>;
  layout: ComponentType<{ children: ReactNode }>;
  onLoad?: Parameters<typeof pageCode>[1]["onLoad"];
  /** Stands around the application, once the console has started. */
  wrap: ComponentType<{ children: ReactNode }>;
}

const siteCode = ({ screens, layout, onLoad }: Site) =>
  pageCode(Object.fromEntries(Object.entries(screens).map(([name, page]) => [`./shared/${name}.tsx`, async () => ({ default: page })])), { layout, onLoad });

function SampleWrap({ children }: { children: ReactNode }) {
  return (
    <UiProvider link={Link} touch={false} sheet={false} rows={consoleStores().rows}>
      {children}
      <RequestTrouble />
    </UiProvider>
  );
}

/** Opens a page, given as the name of a sample or as its data; `app` is what every page is told. */
export async function openPage(what: string | PageData, options: { props?: Props; app?: Partial<App>; site?: Site; storage?: Record<string, string> } = {}): Promise<Opened> {
  closePage();
  // what the browser had kept before the page is opened
  for (const [key, value] of Object.entries(options.storage ?? {})) localStorage.setItem(key, value);
  await texts("en");
  const page = typeof what === "string" ? sample(what) : what;
  const info = options.app ?? {};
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
    if (ready.signal !== config.signal && ready.signal?.aborted) throw new HttpCancelledError("the request was called off", ready.url);
    const headers = Object.fromEntries(Object.entries(ready.headers ?? {}).map(([name, value]) => [name, String(value)]));
    const data = ready.data;
    const form = Object.fromEntries(
      data instanceof FormData ? [...data.entries()].map(([name, value]) => [name, String(value)]) : [...new URLSearchParams(typeof data === "string" ? data : "")],
    );
    const request = { method: ready.method.toUpperCase(), url: ready.url.replace(location.origin, ""), headers, form };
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
  document.documentElement.dataset.device = "desktop";
  // the router stays on the page of the last test until it is given the next one
  if (drawn) await act(() => new Promise<void>((done) => router.replace({ component: shown.component, url: shown.url, props: shown.props, onFinish: () => done() })));
  unwatch = [router.on("start", () => void visits++), router.on("finish", () => void visits--)];
  told.ended = 0;
  told.removed = 0;
  const consoleOptions = options.site ? { ...sampleOptions(), code: siteCode(options.site) } : sampleOptions();
  const Wrap = options.site?.wrap ?? SampleWrap;
  await act(async () => {
    const stopConsole = startConsole(shown as unknown as FirstPage, consoleOptions);
    let unmount = () => {};
    await createInertiaApp({
      defaults: {
        visitOptions: (href, visit) => keptVisit(href, visit) as VisitOptions,
        prefetch: { cacheFor: 5_000, hoverDelay: 75 },
      },
      resolve: (name) => consoleOptions.code.load(name, "desktop") as Promise<ComponentType>,
      progress: { delay: 200, includeCSS: false, showSpinner: false },
      setup({ el, App: InertiaApp, props }) {
        if (!el) return;
        const app = createRoot(el);
        unmount = () => app.unmount();
        app.render(
          <Wrap>
            <InertiaApp {...props} />
          </Wrap>,
        );
      },
    });
    stop = () => {
      unmount();
      stopConsole();
    };
  });
  await waitFor(() => {
    if (root.childElementCount === 0) throw new Error(`the page ${page.component} shows nothing`);
  });
  // the router tells of the first page of a document only
  if (drawn) await act(async () => void document.dispatchEvent(new CustomEvent("inertia:navigate", { detail: { page: shown, type: "initial" } })));
  drawn = true;
  const answered = () => act(async () => void (await Promise.allSettled(answers)));
  return { sent, answer: (next) => (how = next), user: userEvent.setup({ delay: null }), answered };
}

/** Takes the open page down. */
export function closePage(): void {
  // a visit that is still on its way would put its page over that of the next test
  router.cancelAll();
  const end = stop;
  stop = null;
  if (end) act(end);
  for (const off of unwatch.splice(0)) off();
  visits = 0;
  document.body.replaceChildren();
  document.documentElement.removeAttribute("data-theme");
  localStorage.clear();
  sessionStorage.clear();
  document.cookie = `${ROWS_COOKIE}=; Path=/; Max-Age=0`;
}

/** Every visit has ended and nothing is drawn as busy any more. */
export const settled = () =>
  waitFor(() => {
    if (visits > 0 || document.querySelector('[aria-busy="true"]')) throw new Error("the page is still busy");
  });

export function held() {
  let release!: (reply: Answer) => void;
  const reply = new Promise<Answer>((resolve) => (release = resolve));
  return { reply, release };
}

export const dialog = (name: string) => screen.findByRole("dialog", { name });
export const heading = (name: string) => screen.findByRole("heading", { level: 1, name });
export const menuLink = (name: string) => within(screen.getByRole("navigation", { name: "menu" })).getByRole("link", { name });

// an Enter just after a composition is told by the times of the two events, so both get times of their own
const COMPOSED_AT = 1_000;
function at(event: Event, time: number): Event {
  Object.defineProperty(event, "timeStamp", { value: time });
  return event;
}
export const endComposition = (field: Element) => fireEvent(field, at(createEvent.compositionEnd(field), COMPOSED_AT));
export const enterAfterComposition = (field: Element, after: number) => fireEvent(field, at(createEvent.keyDown(field, { key: "Enter" }), COMPOSED_AT + after));
