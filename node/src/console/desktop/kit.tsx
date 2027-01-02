// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
import { usePage } from "@inertiajs/react";
import { ChevronsUpDown, Menu as MenuIcon, Monitor, Settings } from "lucide-react";
import { type ReactNode, useEffect, useRef, useState } from "react";
import { t } from "../../core/i18n.js";
import { Pager } from "../pager.js";
import { RecordTable } from "../table.js";
import { Button } from "../../ui/button.js";
import { Choices } from "../../ui/choices.js";
import { cx } from "../../ui/cx.js";
import { useEdges } from "../../ui/edges.js";
import { Menu } from "../../ui/menu.js";
import { PageRefusal } from "../../inertia/refusal.js";
import { BarFilters } from "../bar-filters.js";
import { PageHead } from "../head.js";
import { Detail } from "../detail.js";
import { FinderSlot } from "../finder.js";
import { type Frame, type Kit, type PageProps, type RecordsProps, useKit } from "../kit.js";
import { NavPanel } from "../nav-panel.js";
import { Flash, MAIN_ID, Mark, SkipLink } from "../shared.js";
import { Link } from "../../ui/provider.js";

function Switch() {
  const shown = useKit().frame.useSwitch();
  // a page of no project keeps the place of the switch, so the menu below stands where it stands on every page
  if (!shown) return <div aria-hidden="true" className="h-9" />;
  if (shown.choices.length < 2) return <p className="h-9 truncate px-2.5 text-sm leading-9 font-medium">{shown.name}</p>;
  return (
    <Choices
      label={shown.label}
      trigger={
        <button type="button" className="flex h-9 w-full items-center gap-2 rounded-md border border-control bg-surface px-2.5 text-left text-sm font-medium hover:bg-hover">
          <span className="min-w-0 flex-1 truncate">{shown.name}</span>
          <ChevronsUpDown aria-hidden="true" className="size-4 text-muted" />
        </button>
      }
      choices={shown.choices}
    />
  );
}

function Sidebar() {
  const { brand, useMenu, useAccount, useAbout } = useKit().frame;
  const { groups, current, hrefOf } = useMenu();
  const { themes, devices, links, signOut } = useAccount();
  const { version, sourceUrl } = useAbout();
  const menu = useRef<HTMLElement>(null);
  // a menu longer than the window fades at the end where more of it is hidden
  const edges = useEdges(menu, groups, true);
  // the item of the page is in sight in a short window too, and clear of the faded end: its scroll margin is as tall as the fade
  useEffect(() => {
    menu.current?.querySelector("[aria-current=page]")?.scrollIntoView({ block: "nearest" });
  }, [current]);
  return (
    <aside className="sticky top-0 flex h-dvh w-60 shrink-0 flex-col border-r bg-sunken max-lg:hidden">
      <Link href={brand.homeHref} className="flex h-14 shrink-0 items-center gap-2.5 px-4 text-md font-semibold">
        <Mark logo={brand.logo} className="size-6" />
        {brand.name}
      </Link>
      <div className="px-3 pb-2">
        <Switch />
        <FinderSlot wide className="mt-2 w-full" />
      </div>
      <nav ref={menu} aria-label={t("nav.label")} className={cx("min-h-0 flex-1 space-y-4 overflow-y-auto px-3 py-2 [scrollbar-width:thin]", edges)}>
        {groups.map((group) => (
          <div key={group.key}>
            <p className="px-2.5 pb-1 text-xs font-medium text-muted">{group.label}</p>
            <ul>
              {group.items.map((item) => (
                <li key={item.key}>
                  <Link
                    href={hrefOf(item)}
                    aria-current={item === current ? "page" : undefined}
                    className="flex h-8 scroll-my-12 items-center gap-2.5 rounded-md px-2.5 text-sm text-ink/80 hover:bg-hover hover:text-ink aria-[current]:bg-surface aria-[current]:font-medium aria-[current]:text-ink aria-[current]:shadow-[0_0_0_1px_var(--line)]"
                  >
                    <item.icon aria-hidden="true" className="size-4 shrink-0 text-muted" />
                    <span className="truncate">{item.label}</span>
                  </Link>
                </li>
              ))}
            </ul>
          </div>
        ))}
      </nav>
      <div className="flex items-center gap-1 border-t px-3 py-2">
        <span className="flex-1 px-2.5 text-xs text-muted">{t("ui.version", version)}</span>
        <Menu label={t("viewMode.label")} trigger={<Button look="ghost" label={t("viewMode.label")} icon={<Monitor />} />} actions={devices} />
        <Menu
          label={t("ui.account")}
          trigger={<Button look="ghost" label={t("ui.account")} icon={<Settings />} />}
          actions={[...themes, ...links, { label: t("ui.source"), href: sourceUrl, plain: true }, signOut && { label: t("nav.logout"), onSelect: signOut }]}
        />
      </div>
    </aside>
  );
}

/** In a small window, such as one of a large zoom, the menu opens from a button, so the content gets the whole width. */
function NarrowMenu() {
  const { brand } = useKit().frame;
  const [open, setOpen] = useState(false);
  const { url } = usePage();
  useEffect(() => setOpen(false), [url]);
  return (
    <div data-frame="" className="flex h-12 items-center gap-2 border-b bg-sunken px-5 lg:hidden">
      <Button look="ghost" label={t("nav.menu.open")} icon={<MenuIcon />} onClick={() => setOpen(true)} />
      <Link href={brand.homeHref} className="flex min-h-8 items-center gap-2 font-semibold">
        <Mark logo={brand.logo} className="size-5" />
        {brand.name}
      </Link>
      <NavPanel open={open} onClose={() => setOpen(false)} />
    </div>
  );
}

function Shell({ children }: { children: ReactNode }) {
  return (
    <div className="lg:flex">
      <SkipLink />
      <NarrowMenu />
      <Sidebar />
      <main id={MAIN_ID} tabIndex={-1} className="min-h-dvh min-w-0 flex-1 outline-none">
        {children}
      </main>
      <Flash className="fixed right-6 bottom-6 z-50 w-96" />
    </div>
  );
}

/** The content grows with the screen up to 1680px; a wider screen keeps it in the middle. */
function Page({ tabs, children, ...head }: PageProps) {
  return (
    <div className="mx-auto max-w-420 space-y-5 px-8 py-7 max-lg:px-5">
      <PageHead {...head} shown={2} />
      <PageRefusal />
      {tabs}
      {children}
    </div>
  );
}

/** The parts of the console on a desktop. */
export const createKit = (frame: Frame): Kit => ({
  frame,
  device: "desktop",
  touch: false,
  sheet: false,
  Shell,
  Page,
  Filters: BarFilters,
  Records: <T,>(props: RecordsProps<T>) => <RecordTable {...props} top="top-0" />,
  Pager,
  Detail,
});
