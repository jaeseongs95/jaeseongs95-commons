// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
import { Head } from "@inertiajs/react";
import type { ReactNode } from "react";
import { t } from "../core/i18n.js";
import { NotChecked } from "../inertia/standing.js";
import { useKit } from "./kit.js";
import { MAIN_ID, Mark } from "./shared.js";

/** The page before the console: one card in the middle, without a menu. */
export function EntryCard({ title, children, wide }: { title: string; children: ReactNode; wide?: boolean }) {
  return (
    <div className={`mx-auto w-full space-y-6 rounded-lg border bg-surface p-6 sm:p-8 ${wide ? "max-w-180" : "max-w-100"}`}>
      <Head title={title} />
      <h1 className="text-xl font-semibold">{title}</h1>
      {children}
    </div>
  );
}

/** The frame of a page without a menu: the product above, its source and version below. */
export function Entry({ children }: { children: ReactNode }) {
  const { brand, useAbout } = useKit().frame;
  const { sourceUrl, version } = useAbout();
  return (
    <div className="flex min-h-dvh flex-col gap-6 px-4 py-8">
      <p className="mx-auto flex items-center gap-2.5 text-md font-semibold">
        <Mark logo={brand.logo} className="size-7" />
        {brand.name}
      </p>
      <main id={MAIN_ID} className="grid flex-1 grid-cols-[minmax(0,1fr)] items-start wrap-anywhere sm:items-center">
        <div>
          <NotChecked />
          {children}
        </div>
      </main>
      <footer className="text-center text-xs text-muted">
        <a href={sourceUrl} rel="noopener noreferrer" className="inline-flex min-h-11 items-center underline-offset-3 hover:underline">
          {t("ui.source")}
        </a>{" "}
        · {t("ui.version", version)}
      </footer>
    </div>
  );
}
