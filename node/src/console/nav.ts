// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// The menu of the console: the application names its places; here they are only told apart.
import type { LucideIcon } from "lucide-react";

export interface NavItem {
  key: string;
  /** Its name in the language of the page. */
  label: string;
  path: string;
  icon: LucideIcon;
  /** Other paths that belong to the item; one that ends with a slash means only the pages below it. */
  also?: string[];
}

export interface NavGroup {
  key: string;
  label: string;
  items: NavItem[];
}

/** The item of the menu that a page belongs to: the one with the longest path that the address starts with. */
export function currentItem<T extends Pick<NavItem, "path" | "also">>(groups: readonly { items: T[] }[], url: string): T | undefined {
  const path = url.split(/[?#]/, 1)[0] ?? "/";
  // a start that ends with a slash means only the pages below it
  const fits = (start: string) => path === start || (start !== "/" && path.startsWith(start.endsWith("/") ? start : `${start}/`));
  let best: T | undefined;
  let length = 0;
  for (const item of groups.flatMap((group) => group.items)) {
    for (const start of [item.path, ...(item.also ?? [])]) {
      if (fits(start) && start.length > length) {
        best = item;
        length = start.length;
      }
    }
  }
  return best;
}
