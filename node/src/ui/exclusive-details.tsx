// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// Long texts on a narrow screen, one open at a time.
import { type ReactNode, useCallback, useId } from "react";
import { Disclosure } from "./layout.js";

/**
 * The first one is open. An open one is read with the page: a box that scrolls inside it cut its lines without a sign. `headHeight`
 * is the height in pixels of the head that stays at the top of the screen, under which an opened one must not start.
 */
export function ExclusiveDetails({ items, headHeight }: { items: { key: string; title: string; content: ReactNode }[]; headHeight: number }) {
  const name = useId();
  const watch = useCallback(
    (box: HTMLDivElement | null) => {
      if (!box) return undefined;
      // details of one name close each other
      box.querySelectorAll(":scope > details").forEach((one) => one.setAttribute("name", name));
      // closing a long one above takes the opened one out of sight; the toggle of a details does not bubble, so it is caught on
      // the way down
      const toggled = (event: Event) => {
        const opened = event.target as HTMLDetailsElement;
        if (opened.open && opened.getBoundingClientRect().top < headHeight) opened.scrollIntoView({ block: "start" });
      };
      box.addEventListener("toggle", toggled, true);
      return () => box.removeEventListener("toggle", toggled, true);
    },
    [name, headHeight],
  );
  return (
    <div className="space-y-2 [&>details]:scroll-mt-16" ref={watch}>
      {items.map((item, index) => (
        <Disclosure key={item.key} title={item.title} open={index === 0}>
          {item.content}
        </Disclosure>
      ))}
    </div>
  );
}
