// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// The beginning of a list in a popup, and a row of it that opens.
import { ChevronRight } from "lucide-react";
import { type ReactNode, useState } from "react";
import { t } from "../core/i18n.js";
import { Button } from "./button.js";

/** The first `first` rows of a list, and the way to all of them; a list of dozens is longer than the screen of a popup. */
export function useFirst<T>(rows: T[], first: number): { shown: T[]; more: ReactNode } {
  const [all, setAll] = useState(false);
  // one or two rows more are shown at once: the button would take the same room
  const whole = all || rows.length <= first + 2;
  return {
    shown: whole ? rows : rows.slice(0, first),
    more: !whole && <Button onClick={() => setAll(true)}>{t("ui.showAllCount", rows.length)}</Button>,
  };
}

/**
 * The text of a row that opens: one line, with the mark that there is more behind it. The mark leads the text, so that it stands
 * at the same place in every row; after texts of different lengths it would not. What the row opens has the whole text.
 */
export const Opens = ({ children }: { children: ReactNode }) => (
  <span className="flex min-w-0 items-center gap-1">
    <ChevronRight aria-hidden="true" className="size-4 shrink-0 text-muted" />
    <span className="min-w-0 truncate">{children}</span>
  </span>
);
