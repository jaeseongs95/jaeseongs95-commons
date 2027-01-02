// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// A neutral sample console, opened as a browser opens one: from the page in the document, against a stand-in server.
import type { VisitOptions } from "@inertiajs/core";
import { createInertiaApp, router, usePage } from "@inertiajs/react";
import { screen, within } from "@testing-library/react";
import { Plus, X } from "lucide-react";
import { type ComponentType, type ReactNode, useLayoutEffect, useState } from "react";
import { createRoot } from "react-dom/client";
import { takeFocusBack, usePageState } from "../src/core/page-state.js";
import type { Device } from "../src/core/types.js";
import { useConfirm } from "../src/inertia/confirm.js";
import { Form, LeaveButton, usePageForm } from "../src/inertia/form.js";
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
import { type Opened, type OpenOptions, type PageData, pageHarness } from "../src/testing/harness.js";
import { Button } from "../src/ui/button.js";
import { Dialog } from "../src/ui/dialog.js";
import { Field, Input } from "../src/ui/field.js";
import { NoMatch } from "../src/ui/layout.js";
import { Parts } from "../src/ui/parts.js";
import { UiProvider } from "../src/ui/provider.js";
import { texts } from "./texts.js";

export { type Answer, held, type Opened, type PageData, type Sent, settled, withProps } from "../src/testing/harness.js";
export { endComposition, enterAfterComposition } from "../src/testing/page.js";

export const APP = {
  console: true,
  signedIn: true,
  owner: true,
  keep: true as boolean | undefined,
  locale: "en",
  device: "desktop" as Device,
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
  const { rows = [], q } = useProps<{ rows?: string[]; q?: string }>();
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
      {q && rows.length === 0 ? (
        <NoMatch onReset={() => router.get("/tasks")} />
      ) : (
        <ul>
          {rows.map((row) => (
            <li key={row}>{row}</li>
          ))}
        </ul>
      )}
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

/** A list that the browser narrows, with a dialog that adds to it and a removal of each row that asks first. */
function Entries() {
  const { entries = [] } = useProps<{ entries?: string[] }>();
  const [words, setWords] = useState("");
  const [adding, setAdding] = useState(false);
  const { ask, dialog: question } = useConfirm();
  const form = usePageForm("/entries", { code: "" }, { onSaved: () => setAdding(false) });
  const note = usePageForm("/entries/note", { note: "" });
  const found = entries.filter((entry) => entry.includes(words));
  return (
    <>
      <h1>Entries</h1>
      <search>
        <input aria-label="Narrow the entries" value={words} onChange={(event) => setWords(event.target.value)} />
      </search>
      {found.length === 0 ? (
        <NoMatch onReset={() => setWords("")} />
      ) : (
        <ul>
          {found.map((entry) => (
            <li key={entry}>
              {entry}
              <Button
                look="danger"
                label={`Delete: ${entry}`}
                icon={<X />}
                onClick={() => ask({ title: "Delete the entry", body: entry, submit: "Delete", action: "/entries/delete", fields: { entry } })}
              />
            </li>
          ))}
        </ul>
      )}
      <Form form={note} save="Keep the note" extra={<LeaveButton then={() => note.setAll({ note: "" })} />}>
        <Field label="Note on the list">{(control) => <Input {...control} {...note.bind("note")} />}</Field>
      </Form>
      <Button onClick={() => setAdding(true)}>Add entry</Button>
      <Dialog open={adding} onClose={() => setAdding(false)} title="Add entry">
        <Form form={form} save="Add">
          <Field label="Code">{(control) => <Input {...control} {...form.bind("code")} />}</Field>
        </Form>
      </Dialog>
      {question}
    </>
  );
}

/** A screen that breaks each rule of the walk once, so that a walk which finds nothing here looks at nothing. */
function Careless() {
  const [words, setWords] = useState("");
  const [editing, setEditing] = useState(false);
  const notes = ["first note", "second note"].filter((note) => note.includes(words));
  return (
    <>
      <h1>Careless</h1>
      <nav aria-label="parts">
        <a href="/notes">Notes</a>
      </nav>
      <search>
        <input aria-label="Narrow the notes" value={words} onChange={(event) => setWords(event.target.value)} />
      </search>
      {notes.length === 0 ? (
        <div data-empty="">Nothing</div>
      ) : (
        <ul>
          {notes.map((note) => (
            <li key={note}>{note}</li>
          ))}
        </ul>
      )}
      <Button look="danger" onClick={() => router.post("/careless/delete")}>
        Delete all
      </Button>
      <button type="button">
        <Plus />
      </button>
      <Button onClick={() => setEditing(true)}>Edit note</Button>
      <Dialog open={editing} onClose={() => setEditing(false)} title="Edit note">
        <form>
          <Field label="Note">{(control) => <Input {...control} name="note" />}</Field>
        </form>
      </Dialog>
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
  entries: Entries,
  careless: Careless,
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
  entries: { component: "entries", url: "/entries", props: { entries: ["alpha entry", "beta entry"] } },
  careless: { component: "careless", url: "/careless", props: {} },
};

/** The data of a sample page; each call gives a copy of its own. */
export function sample(name: string): PageData {
  const page = SAMPLES[name];
  if (!page) throw new Error(`there is no sample of the page ${name}`);
  return structuredClone(page);
}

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

/** Pages of their own with a frame of their own, in place of the sample pages: those of the tests of the console parts. */
export interface Site {
  screens: Record<string, ComponentType>;
  layout: ComponentType<{ children: ReactNode }>;
  onLoad?: Parameters<typeof pageCode>[1]["onLoad"];
  /** Stands around the application, once the console has started. */
  wrap: ComponentType<{ device: Device; children: ReactNode }>;
}

const siteCode = ({ screens, layout, onLoad }: Site) =>
  pageCode(Object.fromEntries(Object.entries(screens).map(([name, page]) => [`./shared/${name}.tsx`, async () => ({ default: page })])), { layout, onLoad });

function SampleWrap({ device, children }: { device: Device; children: ReactNode }) {
  return (
    <UiProvider link={Link} touch={device !== "desktop"} sheet={device === "phone"} rows={consoleStores().rows}>
      {children}
      <RequestTrouble />
    </UiProvider>
  );
}

/** The site of the page that is being opened; each call of openPage says its own. */
let site: Site | undefined;

const harness = pageHarness<App>({
  sample,
  app: APP,
  cookies: [ROWS_COOKIE],
  start: async (shown) => {
    const { locale, device } = (shown.props as unknown as { app: App }).app;
    await texts(locale);
    told.ended = 0;
    told.removed = 0;
    const consoleOptions = site ? { ...sampleOptions(), code: siteCode(site) } : sampleOptions();
    const Wrap = site?.wrap ?? SampleWrap;
    const stopConsole = startConsole(shown as unknown as FirstPage, consoleOptions);
    let unmount = () => {};
    await createInertiaApp({
      defaults: {
        visitOptions: (href, visit) => keptVisit(href, visit) as VisitOptions,
        prefetch: { cacheFor: 5_000, hoverDelay: 75 },
      },
      resolve: (name) => consoleOptions.code.load(name, device) as Promise<ComponentType>,
      progress: { delay: 200, includeCSS: false, showSpinner: false },
      setup({ el, App: InertiaApp, props }) {
        if (!el) return;
        const app = createRoot(el);
        unmount = () => app.unmount();
        app.render(
          <Wrap device={device}>
            <InertiaApp {...props} />
          </Wrap>,
        );
      },
    });
    return () => {
      unmount();
      stopConsole();
    };
  },
});

/** The page as the server writes it into the document or into an answer. */
export const { full, closePage } = harness;

/** Opens a page as the browser opens it: a sample page, or one of the `site`. */
export function openPage(what: string | PageData, { site: own, ...options }: OpenOptions<App> & { site?: Site } = {}): Promise<Opened> {
  site = own;
  return harness.openPage(what, options);
}

export const dialog = (name: string) => screen.findByRole("dialog", { name });
export const heading = (name: string) => screen.findByRole("heading", { level: 1, name });
export const menuLink = (name: string) => within(screen.getByRole("navigation", { name: "menu" })).getByRole("link", { name });
