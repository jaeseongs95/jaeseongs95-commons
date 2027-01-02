// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// A tab whose data the page already has is shown without asking the server.
import { router, usePage } from "@inertiajs/react";
import { isOld } from "../core/page-state.js";
import type { Refusal } from "../core/types.js";
import { visitUnderWay } from "./asked.js";

export interface ShallowTab {
  /** The address of the tab, for when the server has to be asked. */
  href: string;
  /** The parameters of the address that name the tab; the others stay, as they say which data the page holds. */
  parameters: Record<string, string>;
  /** What the tab changes of the properties of the page. */
  changes: (current: Record<string, unknown>) => Record<string, unknown>;
}

/**
 * Shows another tab of the page on the screen. The server is asked where that would be wrong: while an answer is on its way,
 * which would bring the tab that was left, after a refusal, which belongs to the tab it was told on, and from an old page.
 */
export function useShallowTab(): (tab: ShallowTab) => void {
  const { url, props } = usePage();
  const { formErrorDetail } = props as unknown as Refusal;
  return (tab) => {
    if (visitUnderWay() || formErrorDetail || isOld()) return router.visit(tab.href, { preserveScroll: true });
    const address = new URL(url, location.href);
    for (const [name, value] of Object.entries(tab.parameters)) address.searchParams.set(name, value);
    router.push({
      url: address.pathname + address.search,
      preserveState: true,
      preserveScroll: true,
      // what was told once is not told again, as after a visit
      props: (current) => {
        const present = current as Record<string, unknown>;
        return { ...present, ...tab.changes(present), flashKey: null, flashWarningKey: null } as typeof current;
      },
    });
  };
}
