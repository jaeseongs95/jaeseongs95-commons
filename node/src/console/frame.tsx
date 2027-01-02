// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
import { usePage } from "@inertiajs/react";
import { Fragment, type ReactNode, useLayoutEffect } from "react";
import { takeFocusBack, usePageState } from "../core/page-state.js";
import type { Page } from "../inertia/page-code.js";
import { NotChecked, SessionExpired } from "../inertia/standing.js";
import { Entry } from "./entry.js";
import { useKit } from "./kit.js";

/** When a page of the console is shown without the menu, by the name of the page. */
const WITHOUT_MENU = new Map<string, NonNullable<Page["withoutMenu"]>>();

/** The `onLoad` of `pageCode`, beside `layout: Console`: notes the pages that some of their properties show without the menu. */
export function noteWithoutMenu(name: string, page: Page): void {
  if (page.withoutMenu) WITHOUT_MENU.set(name, page.withoutMenu);
  else WITHOUT_MENU.delete(name);
}

/**
 * The menu around a page of the console. Every page of the console has this one frame, so React keeps the menu, and the
 * place it was scrolled to, from one page to the next; a frame of its own would draw the menu anew on the way in and out.
 */
export function Console({ children }: { children: ReactNode }) {
  const { Shell } = useKit();
  const { component, props } = usePage();
  const { standing, drawn } = usePageState();
  useLayoutEffect(takeFocusBack, [standing, drawn]);
  // what was kept leaves the screen with its menu
  if (standing === "expired") {
    return (
      <Entry>
        <SessionExpired />
      </Entry>
    );
  }
  // what writes is locked where it stands (`ui/lock`), so that what only reads stays usable while the page is old
  const page = <Fragment key={drawn}>{children}</Fragment>;
  // the frame of the pages without a menu says by itself that a page was not checked
  return WITHOUT_MENU.get(component)?.(props) ? (
    <Entry>{page}</Entry>
  ) : (
    <Shell>
      <NotChecked />
      {page}
    </Shell>
  );
}
