// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// A list at the left, the chosen row at the right.
import { ChevronLeft } from "lucide-react";
import type { ReactNode } from "react";
import { ButtonLink } from "../ui/button.js";
import { cx } from "../ui/cx.js";

export function MasterDetail({ chosen, list, label, back, detail }: {
  /** A row is chosen. With nothing chosen the list takes the whole width. */
  chosen: boolean;
  /** The list; `compact` while it shares the width with the detail. */
  list: (compact: boolean) => ReactNode;
  /** What the part at the right is, for screen readers. */
  label: string;
  /** The way back to the list on a narrow screen. */
  back: { href: string; label: string };
  /** The chosen row, or what says that one can be chosen. */
  detail: ReactNode;
}) {
  return (
    <div className={cx("grid grid-cols-[minmax(0,1fr)] items-start gap-6", chosen && "lg:grid-cols-2")}>
      {/* a narrow window, such as a zoomed one, has no room beside the list: the chosen row takes its place */}
      <div className={cx("min-w-0", chosen && "max-lg:hidden")}>{list(chosen)}</div>
      {/* beside the list the detail stays on the screen and scrolls by itself */}
      <section aria-label={label} className={cx("min-w-0", chosen ? "lg:sticky lg:top-4 lg:max-h-[calc(100dvh-2rem)] lg:overflow-y-auto" : "-order-1")}>
        {chosen && (
          <ButtonLink href={back.href} className="mb-3 lg:hidden" icon={<ChevronLeft />}>
            {back.label}
          </ButtonLink>
        )}
        {detail}
      </section>
    </div>
  );
}
