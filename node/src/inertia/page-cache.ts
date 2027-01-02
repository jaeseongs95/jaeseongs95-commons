// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// The pages that were shown before, so that one of them is on the screen at once when it is opened again. What is kept is always
// taken as old. Others change the records too, so nothing that is known here could tell that a kept page is still right.
import { router } from "@inertiajs/react";
import type { PageDisk } from "../core/page-disk.js";
import { current, type FirstPage } from "./running.js";

type Props = Record<string, unknown>;

export interface ShownPage {
  component: string;
  url: string;
  props: Props;
}

export interface Kept extends ShownPage {
  /** What of the properties that every answer makes anew stays with this page; the rest is that of the page on the screen. */
  keptAlong: object;
  at: number;
}

/** What was known when a page was asked for. A clearing after that means that its answer is not kept. */
export interface Ticket {
  epoch: number;
  generation: Promise<number | null>;
}

type Stored = Kept & { buster: string };

/** In the order of their last use, the one that was used longest ago first. */
const pages = new Map<string, Kept>();
/** While the disk is being read: the addresses dropped by an error meanwhile, so that the reading does not bring them back. */
let dropped: Set<string> | null = null;
/** The build, the language and the device that the kept pages were made for: another one discards them. */
let buster = "";
let others: BroadcastChannel | null = null;
let disk: PageDisk | null = null;
let epoch = 0;

/** The address without its origin and its part (`#`), as the server names a page. */
export function addressOf(url: string): string {
  const { pathname, search } = new URL(url, location.href);
  return pathname + search;
}

const fresh = (kept: Kept) => Date.now() - kept.at < current().options.pages.maxAgeMs;

export function keptPage(url: string): Kept | undefined {
  const address = addressOf(url);
  const kept = pages.get(address);
  if (!kept || !fresh(kept)) return undefined;
  // used now
  pages.delete(address);
  pages.set(address, kept);
  return kept;
}

/** Takes out what is too old, and what was used longest ago beyond the number that is kept. */
function prune(): void {
  // the disk takes its old ones out with the next write
  for (const [url, kept] of pages) if (!fresh(kept)) pages.delete(url);
  for (const url of pages.keys()) {
    if (pages.size <= current().options.pages.kept) break;
    pages.delete(url);
    void disk?.removeFromDisk(url);
  }
}

export const askedNow = (): Ticket => ({ epoch, generation: disk?.generation() ?? Promise.resolve(null) });

export function dropPage(url: string): void {
  const address = addressOf(url);
  pages.delete(address);
  dropped?.add(address);
  void disk?.removeFromDisk(address);
}

/** Keeps the answer for a page that was asked for, without what is made anew for every answer (`app`, and with it the token). */
export function keepPage(page: ShownPage, ticket: Ticket): void {
  if (ticket.epoch !== epoch) return;
  const { shell, pageNames } = current().options;
  const told = shell(page.props);
  const { app: _, ...props } = page.props;
  // an error takes the page of its address away, and so does an answer that the server does not want kept
  // what is said once after a write is not said again with a kept page
  if (page.component === pageNames.error || page.component === pageNames.signIn || told.keep !== true || props.flashKey || props.flashWarningKey) return dropPage(page.url);
  const url = addressOf(page.url);
  const kept: Kept = { component: page.component, url, props, keptAlong: told.keptAlong, at: Date.now() };
  pages.delete(url);
  pages.set(url, kept);
  prune();
  dropped?.delete(url);
  void disk?.writeDisk(url, { ...kept, buster }, ticket.generation);
}

function forgetHere(): void {
  epoch += 1;
  pages.clear();
  router.flushAll();
}

/** Forgets every kept and fetched page, here, on the disk and in the other tabs: at a write, and when nobody is signed in. */
export function forgetPages(): void {
  forgetHere();
  others?.postMessage("forget");
  void disk?.clearDisk();
}

async function restore(): Promise<void> {
  const started = epoch;
  const meanwhile = new Set<string>();
  dropped = meanwhile;
  const found = (await disk?.readDisk<Stored>((one) => one.buster === buster && fresh(one))) ?? [];
  if (dropped === meanwhile) dropped = null;
  if (epoch !== started) return;
  // what was kept meanwhile was used after all that was read
  const present = [...pages];
  pages.clear();
  for (const [url, one] of found.toSorted(([, one], [, other]) => one.at - other.at)) if (!meanwhile.has(url)) pages.set(url, one);
  for (const [url, one] of present) {
    pages.delete(url);
    pages.set(url, one);
  }
  prune();
}

/** Starts to keep pages for the document that shows `first`; what it returns ends that. */
export function openPages(first: Pick<FirstPage, "version" | "props">, kept: PageDisk): () => void {
  const { shell, pages: options } = current().options;
  const told = shell(first.props);
  disk = kept;
  buster = [first.version, told.locale, told.device].join(" ");
  pages.clear();
  dropped = null;
  epoch += 1;
  // a new document has fetched nothing yet
  router.flushAll();
  others = typeof BroadcastChannel === "undefined" ? null : new BroadcastChannel(options.database);
  others?.addEventListener("message", forgetHere);
  // what was kept is the owner's alone
  if (told.console && told.signedIn && told.owner) void restore();
  else forgetPages();
  return () => {
    others?.close();
    others = null;
    disk?.closeDisk();
    disk = null;
    // a reading that is still under way brings nothing back
    epoch += 1;
    pages.clear();
  };
}
