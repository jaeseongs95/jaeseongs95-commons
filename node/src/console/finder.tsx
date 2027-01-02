// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// Finds a page or a record from anywhere, by its name or its number.
import { Combobox } from "@base-ui/react/combobox";
import { Dialog } from "@base-ui/react/dialog";
import { router } from "@inertiajs/react";
import { AppWindow, type LucideIcon, Search, X } from "lucide-react";
import { createContext, type ReactNode, useContext, useEffect, useRef, useState } from "react";
import { t } from "../core/i18n.js";
import { holdComposingEnter } from "../core/ime.js";
import { useLate } from "../core/late.js";
import { Button } from "../ui/button.js";
import { cx } from "../ui/cx.js";
import { useRemoteSearch } from "../ui/remote-search.js";
import { useKit } from "./kit.js";

/** A record that the server found. */
export interface Hit {
  entity: string;
  id: string;
  title: string;
  state: string;
}

/** What the search leads to: a record or a page. */
export interface Target {
  key: string;
  title: string;
  address: string;
  /** What a record is, such as its kind and id, in a second line. */
  detail?: ReactNode;
  /** The state of a record, as a mark such as a `Status`. A target without one is told apart as a page by its sign. */
  status?: ReactNode;
  /** The sign of a page, the one that it has in the menu. */
  icon?: LucideIcon;
}

export interface FinderProps {
  /** Asks the server for the records whose text has the words; `more` says that there are more than these. */
  search: (text: string, signal: AbortSignal) => Promise<{ items: Hit[]; more: boolean }>;
  /** What a record is shown as and where it leads; null for one that has no page. */
  describe: (hit: Hit) => Target | null;
  /** The pages that can be found by their names. */
  pages: Target[];
  /** Where the browser keeps the records chosen before, and how many of them it keeps. */
  recent: { key: string; limit: number };
  /** Says what can be typed, in the empty box. */
  hint: string;
}

/** The records chosen before, newest first. What is kept beyond the limit, such as by an older build, is left out. */
function readRecent({ key, limit }: FinderProps["recent"]): Hit[] {
  try {
    const kept: unknown = JSON.parse(localStorage.getItem(key) ?? "[]");
    return Array.isArray(kept)
      ? kept.filter((one): one is Hit => ["entity", "id", "title", "state"].every((name) => typeof one?.[name] === "string")).slice(0, limit)
      : [];
  } catch (failure) {
    console.error("the records found before could not be read", failure); // the storage is blocked
    return [];
  }
}

function remember(recent: FinderProps["recent"], hit: Hit): void {
  try {
    const others = readRecent(recent).filter((one) => one.entity !== hit.entity || one.id !== hit.id);
    localStorage.setItem(recent.key, JSON.stringify([hit, ...others].slice(0, recent.limit)));
  } catch (failure) {
    console.error("the found record could not be kept", failure); // it is only not shown the next time
  }
}

/** Takes the records chosen before out of the browser, such as when somebody else signs in. */
export function forgetFound(key: string): void {
  try {
    localStorage.removeItem(key);
  } catch (failure) {
    console.error("the records found before could not be removed", failure);
  }
}

/** How long the typing has to rest before the server is asked. */
const REST_MILLIS = 200;

type Found = Target & { hit?: Hit };

function Results({ search, describe, pages, recent, hint, onClose }: FinderProps & { onClose: () => void }) {
  const { touch } = useKit();
  const [typed, setTyped] = useState("");
  // the list follows the words at once: the first answer is chosen for Enter only where no older list stood under the new words
  const text = typed.trim();
  const { answer, waiting, failed, retry } = useRemoteSearch(typed, search, REST_MILLIS);
  const input = useRef<HTMLInputElement>(null);
  const [before] = useState(() => readRecent(recent));
  // the answer of older words is neither shown nor open to Enter
  const records: Found[] = (text ? (answer?.items ?? []) : before).flatMap((hit) => {
    const target = describe(hit);
    return target ? [{ ...target, hit }] : [];
  });
  const items: Found[] = [...records, ...pages.filter((page) => page.title.toLowerCase().includes(text.toLowerCase()))];
  const late = useLate(waiting);
  return (
    <Combobox.Root
      inline
      open
      autoHighlight
      items={items}
      filter={null}
      itemToStringLabel={(target: Found) => target.title}
      value={null}
      inputValue={typed}
      onInputValueChange={(value, { reason }) => reason !== "item-press" && setTyped(value)}
      onValueChange={(target: Found | null) => {
        if (!target) return;
        if (target.hit) remember(recent, target.hit);
        onClose();
        router.visit(target.address);
      }}
    >
      <div className="relative border-b">
        <Search aria-hidden="true" className="absolute top-1/2 left-4 size-4 -translate-y-1/2 text-muted" />
        <Combobox.Input
          ref={input}
          onKeyDown={holdComposingEnter}
          aria-label={t("ui.find")}
          placeholder={hint}
          className="h-14 w-full rounded-t-lg bg-transparent pr-14 pl-11 text-base -outline-offset-2"
        />
      </div>
      <output className="block px-4 pt-3 text-sm text-muted empty:hidden">
        {late
          ? t("ui.find.busy")
          : failed
            ? t("ui.find.failed")
            : items.length === 0 && !waiting
              ? t("ui.nothingFound")
              : answer?.more
                ? t("ui.find.more")
                : null}
      </output>
      {failed && (
        <div className="px-4 pt-2">
          <Button
            onClick={() => {
              // the button goes with the message, so the focus goes back to the words
              input.current?.focus();
              retry();
            }}
          >
            {t("error.page.retry")}
          </Button>
        </div>
      )}
      <Combobox.List aria-busy={waiting} className="min-h-0 flex-1 overflow-y-auto overscroll-contain p-2">
        {(target: Found) => (
          <Combobox.Item
            key={target.key}
            value={target}
            className={cx(
              "flex cursor-default items-center gap-3 rounded-md px-3 py-1.5 item-highlight select-none",
              touch ? "min-h-12" : "min-h-10 text-sm",
            )}
          >
            <span className="min-w-0 flex-1">
              <span className="line-clamp-2" title={target.title}>{target.title}</span>
              {target.detail && <span className="block text-xs text-muted">{target.detail}</span>}
            </span>
            {target.status ?? (
              // a page is told from a record by its sign in the menu, not by a word repeated on every row
              <span className="text-muted">
                {target.icon ? <target.icon aria-hidden="true" className="size-4" /> : <AppWindow aria-hidden="true" className="size-4" />}
                <span className="sr-only">{t("ui.find.page")}</span>
              </span>
            )}
          </Combobox.Item>
        )}
      </Combobox.List>
    </Combobox.Root>
  );
}

const editable = (target: EventTarget | null) =>
  target instanceof HTMLElement && !!target.closest("input, textarea, select, [contenteditable]");

/** How the frame of a device shows the button of the search; `wide` says what it is for and which keys open it. */
const Place = createContext<{ wide?: boolean; className?: string }>({});

/** The search of the application, `Frame.finder`, as the frame of a device places it. */
export function FinderSlot({ wide, className }: { wide?: boolean; className?: string }) {
  const { finder } = useKit().frame;
  return <Place value={{ wide, className }}>{finder}</Place>;
}

/** The button of the search and its popup. Ctrl+K opens it from anywhere, "/" where nothing is typed into. */
export function Finder(props: FinderProps) {
  const { sheet } = useKit();
  const { wide, className } = useContext(Place);
  const [open, setOpen] = useState(false);
  useEffect(() => {
    const pressed = (event: KeyboardEvent) => {
      if (event.isComposing || event.altKey || document.querySelector("[role=dialog], [role=alertdialog]")) return;
      const quick = event.key === "/" && !event.ctrlKey && !event.metaKey && !editable(event.target);
      if (!quick && !((event.ctrlKey || event.metaKey) && !event.shiftKey && event.key.toLowerCase() === "k")) return;
      event.preventDefault();
      setOpen(true);
    };
    document.addEventListener("keydown", pressed);
    return () => document.removeEventListener("keydown", pressed);
  }, []);
  return (
    <Dialog.Root open={open} onOpenChange={setOpen}>
      <Dialog.Trigger
        render={
          wide ? (
            <button
              type="button"
              aria-keyshortcuts="Control+K"
              className={cx(
                "flex h-8 items-center gap-2.5 rounded-md border border-control bg-surface px-2.5 text-sm text-muted hover:text-ink",
                className,
              )}
            >
              <Search aria-hidden="true" className="size-4" />
              <span className="flex-1 text-left">{t("ui.find")}</span>
              <kbd aria-hidden="true" className="font-sans text-xs">Ctrl K</kbd>
            </button>
          ) : (
            <Button look="ghost" label={t("ui.find")} title={`${t("ui.find")} (Ctrl+K)`} icon={<Search />} className={className} />
          )
        }
      />
      <Dialog.Portal>
        <Dialog.Backdrop className="fixed inset-0 z-40 bg-black/40 transition-opacity duration-200 data-ending-style:opacity-0 data-starting-style:opacity-0" />
        <Dialog.Popup
          aria-modal="true"
          className={cx(
            "fixed z-50 flex flex-col bg-surface shadow-pop transition-opacity duration-150 data-ending-style:opacity-0 data-starting-style:opacity-0",
            sheet ? "inset-0" : "top-[12dvh] left-1/2 max-h-[70dvh] w-[calc(100vw-48px)] max-w-160 -translate-x-1/2 rounded-lg",
          )}
        >
          <Dialog.Title className="sr-only">{t("ui.find")}</Dialog.Title>
          <Results {...props} onClose={() => setOpen(false)} />
          <Dialog.Close render={<Button look="ghost" label={t("common.close")} icon={<X />} className="absolute top-1.5 right-2" />} />
        </Dialog.Popup>
      </Dialog.Portal>
    </Dialog.Root>
  );
}
