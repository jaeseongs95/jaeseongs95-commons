// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// Starts the console for the document: what its modules listen to is connected here and nowhere else.
import { router } from "@inertiajs/react";
import { columnStore } from "../core/columns.js";
import { pageDisk } from "../core/page-disk.js";
import { rowStore } from "../core/rows.js";
import { themeStore } from "../core/theme.js";
import { partInAddress } from "../ui/parts.js";
import { watchAsked } from "./asked.js";
import { watchPages } from "./page-visits.js";
import { watchRefusal } from "./refusal.js";
import { connectRequests } from "./requests.js";
import { type ConsoleOptions, type FirstPage, running, setRunning } from "./running.js";

/** The same page opened anew, such as for its next rows or a filter, keeps the part of it that is open. */
const keepPart = () =>
  router.on("before", ({ detail: { visit } }) => {
    if (visit.method === "get" && visit.url.pathname === location.pathname && !visit.url.hash) visit.url.hash = partInAddress();
  });

/**
 * Connects the console to the router for the document that shows `first`, before `createInertiaApp` draws it; what it returns
 * takes all of that away again.
 */
export function startConsole(first: FirstPage, options: ConsoleOptions): () => void {
  if (running()) throw new Error("a console is already running");
  // made first, so that a wrong option is refused before anything listens
  const stores = {
    theme: themeStore(`${options.storage}.theme`),
    columns: columnStore(`${options.storage}.columns`),
    rows: rowStore(`${options.storage}.rows`, options.rows),
  };
  const disk = pageDisk(options.pages);
  setRunning({ options, stores });
  const stops = [
    keepPart(),
    connectRequests(first),
    watchPages(first, disk),
    watchRefusal(),
    // after the pages, which cancel a replaced visit as it starts
    watchAsked(),
    stores.theme.followSystemTheme(),
  ];
  // a choice from before the cookie is told before the next list is asked for
  stores.rows.rememberRows(null);
  let stopped = false;
  return () => {
    if (stopped) return;
    stopped = true;
    stops.forEach((stop) => stop());
    setRunning(null);
  };
}
