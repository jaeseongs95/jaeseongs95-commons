// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// Follows the navigations: shows a kept page at once, asks the server for every old one, and lets only the answer to the newest
// navigation make the page current.
import { type ActiveVisit, http, type HttpResponse, type PendingVisit } from "@inertiajs/core";
import { router } from "@inertiajs/react";
import type { PageDisk } from "../core/page-disk.js";
import { drawAnew, isOld, resetPageState, setStanding, standing, tellSignedIn, wrote } from "../core/page-state.js";
import type { Device, Refusal } from "../core/types.js";
import { addressOf, askedNow, dropPage, forgetPages, keepPage, keptPage, openPages, type ShownPage, type Ticket } from "./page-cache.js";
import { current, type FirstPage } from "./running.js";

type Props = Record<string, unknown>;

/** How long an old page waits for its answer, and a fetch ahead for its own, before it is given up. */
export const CHECK_LIMIT_MS = 15_000;

/** The header that marks the request that asks for the page on the screen itself. */
const checkHeader = () => current().options.headers.check;
/** The header that marks a request that is not to be sent; it never reaches the server. */
const unsentHeader = () => current().options.headers.unsent;

/** The properties of an object in one order, as the server may write those of a map in any. */
const inOrder = (value: unknown): unknown =>
  value && typeof value === "object" && !Array.isArray(value) ? Object.fromEntries(Object.entries(value).toSorted(([one], [other]) => one.localeCompare(other))) : value;

/**
 * Whether two answers for a page say the same. What the server makes anew for every answer (`volatileProps` of the console) is
 * left out, at every depth.
 */
export function saysTheSame(one: object, other: object): boolean {
  const { volatileProps } = current().options;
  const said = (props: object) => JSON.stringify(props, (name, value: unknown) => (volatileProps.has(name) ? undefined : inOrder(value)));
  return said(one) === said(other);
}

/** A fetch ahead of a page, which is no navigation and tells nothing. */
export const isAhead = (visit: { headers: Record<string, unknown> }): boolean => visit.headers["Purpose"] === "prefetch";

/** The page on the screen, and the one that was there when it became old. */
let shown: ShownPage | null = null;
let base: ShownPage | null = null;
/** The newest navigation: the id of its visit, or a word for the way back and for giving up. */
let latest: string | null = null;
let latestAddress = "";
/** The newest navigation stays on its page, such as a sort or a filter: what was typed and the focus stay, also on an old page. */
let latestStays = false;
/** The navigations that have not been sent yet: Inertia sends an instant visit late. */
const unsent = new Set<string>();
/** Those of them that a newer one replaced: they are not sent, and no answer of theirs is applied. */
const replaced = new Set<string>();
/** The navigation that waits for a fetch ahead instead of asking by itself. */
let waiting: PendingVisit | null = null;
const asked = new Map<string, Ticket>();
const limits = new Map<string, number>();
/** The writes that are on their way. */
const writing = new Set<string>();
let limit = 0;

function replaceLatest(next: string): void {
  if (latest && unsent.has(latest)) replaced.add(latest);
  latest = next;
  waiting = null;
}

const unarm = () => window.clearTimeout(limit);

function arm(): void {
  unarm();
  limit = window.setTimeout(giveUp, CHECK_LIMIT_MS);
}

function checking(page: ShownPage | null): void {
  base = page ?? base ?? shown;
  // what was taken off the screen with the session does not come back before an answer
  if (standing() === "expired") return;
  setStanding("checking");
  arm();
}

function giveUp(): void {
  replaceLatest("gave up");
  router.cancelAll({ async: false, prefetch: false });
  router.flushAll();
  setStanding("failed");
}

/** Asks the server for the address on the screen. A visit that takes the place of the page, so no answer lands elsewhere. */
export function check(): void {
  router.visit(location.pathname + location.search + location.hash, {
    replace: true,
    preserveState: true,
    preserveScroll: true,
    // a fetch ahead of the same address was asked for before the page was shown, so it must not answer this
    headers: { [checkHeader()]: "1" },
  });
}

export function retry(): void {
  router.flushAll();
  check();
}

/** A page said that nobody is signed in: nothing kept stays, and an old page leaves the screen. */
export function sessionEnded(): void {
  forgetPages();
  current().options.onSessionEnd();
  tellSignedIn(false);
  if (!isOld()) return;
  replaceLatest("signed out");
  unarm();
  setStanding("expired");
}

interface Asked {
  method?: string;
  data?: unknown;
  only?: string[];
  except?: string[];
  preserveState?: unknown;
  async?: boolean;
  prefetch?: boolean;
}

/** The device that the pages are drawn for, which the application sets on the document. */
const shownDevice = () => document.documentElement.dataset.device as Device;

/**
 * Lets Inertia show the kept page of an address at once (an instant visit) while it asks the server for it. Only when the code of
 * that page is here: while it loads, Inertia would drop the page but still send its request later. A visit that keeps the state of
 * its page, such as a filter, stays on the page it has.
 */
export function keptVisit(href: string, options: Asked): { component?: string; pageProps?: (current: Props) => Props } {
  const { method = "get", data, only, except, preserveState, async, prefetch } = options;
  if (prefetch || async || preserveState || method !== "get" || only?.length || except?.length) return {};
  if (data && Object.keys(data).length > 0) return {};
  const kept = keptPage(href);
  // what was fetched ahead and is here is newer than what was kept
  if (!kept || !current().options.code.isLoaded(kept.component, shownDevice()) || router.getCached(href)) return {};
  return {
    component: kept.component,
    pageProps: (present) => {
      // one that is still on its way may never come, and Inertia would apply it over a later page
      if (router.getPrefetching(href)) {
        router.flushAll();
        waiting = null;
      }
      const props = { ...kept.props, app: { ...(present.app as object), ...kept.keptAlong } };
      checking({ component: kept.component, url: kept.url, props });
      return props;
    },
  };
}

function answered(page: ShownPage): void {
  unarm();
  if (isOld() && base && base.component === page.component) {
    const sameAddress = addressOf(base.url) === addressOf(page.url);
    if (sameAddress ? !saysTheSame(base.props, page.props) : !latestStays) drawAnew();
  }
  base = null;
  setStanding("current");
}

const limited = (id: string, over: () => void) =>
  limits.set(
    id,
    window.setTimeout(() => {
      limits.delete(id);
      over();
    }, CHECK_LIMIT_MS),
  );

function unlimit(id: string): void {
  window.clearTimeout(limits.get(id));
  limits.delete(id);
}

/** A fetch ahead failed or never ended: it is thrown away, and a navigation that waited for it asks by itself. */
function dropFetches(url: URL): void {
  router.flushAll();
  const held = waiting;
  if (held && addressOf(held.url.href) === addressOf(url.href)) {
    router.visit(held.url.href, { replace: held.replace, preserveState: held.preserveState, preserveScroll: held.preserveScroll });
  }
}

/** Keeps what was fetched ahead like a page that was shown, and loads its code. */
function fetched(response: HttpResponse, visit: PendingVisit): void {
  const ticket = asked.get(visit.id);
  asked.delete(visit.id);
  unlimit(visit.id);
  if (response.status >= 400 || !response.headers["x-inertia"]) {
    dropPage(visit.url.href);
    return dropFetches(visit.url);
  }
  const page = JSON.parse(response.data) as ShownPage;
  const { shell, pageNames, code } = current().options;
  const told = shell(page.props);
  if (!told.console || !told.signedIn || page.component === pageNames.signIn) return sessionEnded();
  if (!told.owner) return forgetPages();
  if (ticket) keepPage(page, ticket);
  if (page.component === pageNames.error) return;
  // without its code the page would not be shown at once; it is loaded again when it is opened
  void code.load(page.component, shownDevice()).catch((failure) => console.error("the code of a page could not be fetched ahead", failure));
}

/** Starts for the document that `first` opened, whose pages stay in `disk`; what it returns ends that. */
export function watchPages(first: FirstPage, disk: PageDisk): () => void {
  shown = first;
  base = null;
  latest = null;
  waiting = null;
  unsent.clear();
  replaced.clear();
  asked.clear();
  writing.clear();
  const { code, shell } = current().options;
  code.forget();
  resetPageState(shell(first.props).signedIn);
  const closePages = openPages(first, disk);
  const popped = (event: PopStateEvent) => {
    // a part of the same page (`#`) has no state, and Inertia asks nothing for it
    if (event.state === null) return;
    // the page comes back later, once Inertia has read it from the history; nothing is written from now on
    replaceLatest("back");
    checking(null);
  };
  const restored = (event: PageTransitionEvent) => {
    if (!event.persisted) return;
    checking(shown);
    check();
  };
  const online = () => {
    if (standing() === "failed") retry();
  };
  window.addEventListener("popstate", popped);
  window.addEventListener("pageshow", restored);
  window.addEventListener("online", online);
  const stops = [
    http.onRequest((request) => (request.headers?.[unsentHeader()] ? { ...request, signal: AbortSignal.abort() } : request)),
    router.on("before", (event) => {
      const { visit } = event.detail;
      // refused by an earlier listener, such as while a form is being sent
      if (event.defaultPrevented) return;
      // a fetch ahead is noted when it is sent, as one that is here already is not sent again
      if (visit.prefetch || visit.async) return;
      replaceLatest(visit.id);
      unsent.add(visit.id);
      latestAddress = visit.url.href;
      latestStays = visit.preserveState === true && !visit.headers[checkHeader()];
      if (visit.method !== "get") return unarm();
      asked.set(visit.id, askedNow());
      waiting = router.getPrefetching(visit.url.href) ? visit : null;
      // an expired page stays away until an answer is there
      if (standing() !== "expired" && isOld()) {
        setStanding("checking");
        arm();
      }
    }),
    router.on("start", ({ detail: { visit } }) => {
      if (isAhead(visit)) {
        asked.set(visit.id, askedNow());
        const giveUpFetch = () => {
          asked.delete(visit.id);
          dropFetches(visit.url);
        };
        const silent = () => {
          unlimit(visit.id);
          giveUpFetch();
          return false as const;
        };
        // set on the visit itself, so that neither the events of all visits nor a message hear of it
        const own = visit as ActiveVisit;
        own.onNetworkError = silent;
        own.onHttpException = silent;
        return void limited(visit.id, giveUpFetch);
      }
      unsent.delete(visit.id);
      if (replaced.delete(visit.id)) {
        // Inertia throws the answer away, and the request handler below keeps the request from being sent
        visit.cancelled = true;
        visit.headers = { ...visit.headers, [unsentHeader()]: "1" };
        // no finish is told for it
        return void asked.delete(visit.id);
      }
      if (visit.method === "get") return;
      writing.add(visit.id);
      forgetPages();
    }),
    router.on("prefetched", ({ detail: { response, visit } }) => fetched(response, visit)),
    router.on("success", ({ detail: { page, visitId } }) => {
      const ticket = visitId === undefined ? undefined : asked.get(visitId);
      if (visitId !== undefined) {
        asked.delete(visitId);
        // one that was answered by what was fetched ahead is never sent
        unsent.delete(visitId);
      }
      shown = page as unknown as ShownPage;
      const told = current().options.shell(page.props);
      const { formErrorDetail } = page.props as unknown as Refusal;
      // the forms may now be filled from what the write left; a refused one changed nothing
      if (visitId !== undefined && writing.has(visitId) && !formErrorDetail) wrote();
      tellSignedIn(told.signedIn);
      if (!told.console || !told.signedIn || !told.owner) forgetPages();
      else if (ticket) keepPage(shown, ticket);
      if (visitId === latest) answered(shown);
    }),
    router.on("finish", ({ detail: { visit } }) => {
      unlimit(visit.id);
      asked.delete(visit.id);
      unsent.delete(visit.id);
      replaced.delete(visit.id);
      writing.delete(visit.id);
      // whether it succeeded or not: a write whose answer was lost may have been done
      if (visit.method !== "get") forgetPages();
      if (visit.id === latest && standing() === "checking") {
        unarm();
        setStanding("failed");
      }
    }),
    // a page that was refused or failed is not right any more, such as that of a record that was deleted
    router.on("httpException", () => void (latestAddress && dropPage(latestAddress))),
    router.on("clientVisit", ({ detail: { page } }) => void (shown = page as unknown as ShownPage)),
    router.on("navigate", ({ detail: { page, type } }) => {
      shown = page as unknown as ShownPage;
      if (type !== "history") return;
      base = shown;
      // a newer navigation may already be on its way
      if (latest === null || latest === "back") {
        checking(shown);
        check();
      }
    }),
  ];
  return () => {
    window.removeEventListener("popstate", popped);
    window.removeEventListener("pageshow", restored);
    window.removeEventListener("online", online);
    stops.forEach((stop) => stop());
    unarm();
    limits.forEach((timer) => window.clearTimeout(timer));
    limits.clear();
    closePages();
    resetPageState(false);
  };
}
