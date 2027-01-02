// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// What several tabs of the OAuth page share.
import { usePage } from "@inertiajs/react";
import { ChevronLeft, ChevronsLeft } from "lucide-react";
import { type ReactNode, useState } from "react";
import { useKit } from "./kit.js";
import { stepAsAsked, useAsked } from "../inertia/asked.js";
import { t } from "../core/i18n.js";
import type { Paging } from "../core/types.js";
import { ButtonLink } from "../ui/button.js";
import { Dialog } from "../ui/dialog.js";
import { Facts } from "../ui/layout.js";

/** A list whose cursor ran past its last row still needs the way back: to the page before, and without one to the first page. */
export function ListPager({ paging, total, shown, sizes }: { paging: Paging; total?: number; shown: number; sizes: number[] }) {
  const { Pager } = useKit();
  const { url } = usePage();
  useAsked();
  const back = paging.previousHref ?? paging.firstHref;
  if (shown === 0 && back) {
    return (
      <ButtonLink href={stepAsAsked(back, url)} icon={paging.previousHref ? <ChevronLeft /> : <ChevronsLeft />}>
        {t(paging.previousHref ? "paging.previous" : "paging.first")}
      </ButtonLink>
    );
  }
  return <Pager paging={paging} total={total} shown={shown} sizes={sizes} />;
}

/** Everything about one row, for what a narrow list leaves out. */
export function useDetails<T>(title: (row: T) => string, facts: (row: T) => ([string, ReactNode] | false | null)[]) {
  const [row, setRow] = useState<T | null>(null);
  return {
    open: (next: T) => setRow(() => next),
    dialog: (
      <Dialog open={row !== null} onClose={() => setRow(null)} title={row === null ? "" : title(row)} side>
        {row !== null && <Facts items={facts(row)} />}
      </Dialog>
    ),
  };
}
