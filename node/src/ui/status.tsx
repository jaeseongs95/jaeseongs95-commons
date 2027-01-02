// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
import type { ReactNode } from "react";
import { cx } from "./cx.js";

export type Tone = "neutral" | "info" | "good" | "warn" | "bad";

const DOT: Record<Tone, string> = { neutral: "bg-control", info: "bg-info", good: "bg-good", warn: "bg-warn", bad: "bg-bad" };
const SOFT: Record<Tone, string> = {
  neutral: "bg-sunken text-ink",
  info: "bg-info-soft text-info",
  good: "bg-good-soft text-good",
  warn: "bg-warn-soft text-warn",
  bad: "bg-bad-soft text-bad",
};

/**
 * A state in a list or beside a value: a dot and its name. The application says which tone a state of its own has. A `ring` is
 * a dot that is only its edge, of the color of work: for what is reported and not yet checked. The value of the state, when
 * given, stands on the element as `data-state`, so that a check of screens tells rows of different states apart.
 */
export const Status = ({ tone, ring, state, children, className }: { tone: Tone; ring?: boolean; state?: string | null; children: ReactNode; className?: string }) => (
  <span data-state={state ?? undefined} className={cx("inline-flex items-center gap-1.5 whitespace-nowrap", className)}>
    <span aria-hidden="true" className={cx("size-2 shrink-0 rounded-full", ring ? "border-[1.5px] border-info" : DOT[tone])} />
    {children}
  </span>
);

/** A state that has to be seen at once, such as the one of the page itself; `state` as for `Status`. */
export const Badge = ({ tone, state, children, className }: { tone: Tone; state?: string | null; children: ReactNode; className?: string }) => (
  <span data-state={state ?? undefined} className={cx("inline-flex min-h-6 items-center rounded-sm px-2 py-0.5 text-xs font-medium", SOFT[tone], className)}>{children}</span>
);

export type NoticeTone = Exclude<Tone, "neutral">;

/** A message that belongs to a part of the page. */
export const Notice = ({ tone, title, children, actions, alert, live, focusTarget }: { tone: NoticeTone; title?: ReactNode; children?: ReactNode; actions?: ReactNode; alert?: boolean; /** It appears while the page is used. */ live?: boolean; /** The page gives it the focus, such as the answer to a save. */ focusTarget?: boolean }) => (
  <div role={alert ? "alert" : live ? "status" : undefined} tabIndex={focusTarget ? -1 : undefined} className={cx("flex flex-wrap items-center gap-x-4 gap-y-2 rounded-md px-4 py-3", focusTarget && "outline-none", SOFT[tone])}>
    <div className="min-w-0 flex-1 basis-60 space-y-1">
      {title && <p className="font-semibold">{title}</p>}
      {children && <div className="text-ink">{children}</div>}
    </div>
    {actions}
  </div>
);
