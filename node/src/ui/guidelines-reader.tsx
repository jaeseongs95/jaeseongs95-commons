// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// A long Markdown text as it is read: drawn one page at a time.
import { ChevronLeft, ChevronRight } from "lucide-react";
import { useState } from "react";
import { t } from "../core/i18n.js";
import { Button } from "./button.js";
import { Select } from "./field.js";
import { Markdown } from "./markdown.js";
import { TextBox } from "./more.js";
import { shortTitle } from "./text.js";

/** A marker of an item of a list with its spaces; what follows is indented by their width. */
const ITEM = /^([-+*]|\d{1,9}[.)])( +|$)/;
const FENCE = /^ {0,3}(`{3,}|~{3,})/;
/** What begins a block of its own, also right after a line of a paragraph: an item, a heading, a fence or a quote. */
const STARTS_BLOCK = /^(?:[-+*] |\d{1,9}[.)] |#{1,6} |```|~~~|>)/;

/**
 * Cuts a long text before its headings and after its blank lines, never inside a fenced block, also one that is indented as the
 * content of an item of a list. `Markdown` shows a text that is too long to draw as it is written; each page is about
 * `pageLength` characters, short enough to be drawn.
 */
export function pagesOf(text: string, pageLength: number): string[] {
  const blocks: string[] = [];
  let block = "";
  let fence = "";
  /** The indent of the content that the open fence stands in. */
  let base = 0;
  /** The indents of the content of the open items of lists, the innermost last. */
  const items: number[] = [];
  let blank = false;
  for (const line of text.split("\n")) {
    const empty = !line.trim();
    const indent = line.length - line.trimStart().length;
    if (!empty) {
      // a line that is indented less than the content of an item ends it, and a fence in it with it; a line of a paragraph that
      // follows at once goes on with the item all the same
      const goesOn = !blank && !fence && !STARTS_BLOCK.test(line.trimStart());
      while (!goesOn && items.length > 0 && indent < items.at(-1)!) items.pop();
      if (fence && indent < base) fence = "";
    }
    if (!fence && block && (blank || /^#{1,6}\s/.test(line))) {
      blocks.push(block);
      block = "";
    }
    block += `${line}\n`;
    blank = empty;
    if (empty) continue;
    if (fence) {
      const inside = line.slice(base);
      const mark = FENCE.exec(inside);
      if (mark && mark[1]!.startsWith(fence) && !inside.slice(mark[0].length).trim()) fence = "";
      continue;
    }
    // the content of this line, past the markers of the items that it begins
    let column = items.at(-1) ?? 0;
    let rest = line.slice(column);
    for (;;) {
      const space = rest.length - rest.trimStart().length;
      const item = space < 4 ? ITEM.exec(rest.slice(space)) : null;
      if (!item) break;
      // more than four spaces after the marker are an indented block of code, which starts one space after it
      const gap = item[2]!.length > 4 || item[2]!.length === 0 ? 1 : item[2]!.length;
      const width = space + item[1]!.length + gap;
      column += width;
      items.push(column);
      rest = rest.slice(width);
    }
    const mark = FENCE.exec(rest);
    // backticks after backticks make a line of code, not the start of a block
    if (mark && !(mark[1]!.startsWith("`") && rest.slice(mark[0].length).includes("`"))) {
      fence = mark[1]!;
      base = column;
    }
  }
  blocks.push(block);
  const pages: string[] = [];
  let page = "";
  for (const next of blocks) {
    // a heading starts a new page early rather than standing at the foot of a full one
    if (page && (page.length + next.length > pageLength || (page.length > pageLength / 2 && next.startsWith("#")))) {
      pages.push(page);
      page = "";
    }
    page += next;
  }
  pages.push(page);
  return pages;
}

/** The first heading of a page, for its name in the list of pages; the page below has the whole of it. */
const headingOf = (page: string) => {
  const heading = /^#{1,6}[ \t]+(\S.*)$/m.exec(page)?.[1];
  return heading && shortTitle(heading, 80);
};

export function GuidelinesReader({
  text,
  label,
  pageLabel,
  pageLength,
}: {
  text: string;
  /** The name of the text. */
  label: string;
  /** The name of a page among the others, such as "Page 2 of 5". */
  pageLabel: (page: number, pages: number) => string;
  /** About so many characters stand on one page. */
  pageLength: number;
}) {
  const [chosen, setChosen] = useState(0);
  const pages = pagesOf(text, pageLength);
  const now = Math.min(chosen, pages.length - 1);
  return (
    <div className="space-y-3">
      {/* above the box of the text, so that the way to another page stays in sight */}
      {pages.length > 1 && (
        <nav aria-label={t("paging.label")} className="flex items-center gap-2">
          <Select
            aria-label={t("paging.label")}
            className="mr-auto min-w-0"
            value={String(now)}
            options={pages.map((page, index) => ({
              value: String(index),
              label: [pageLabel(index + 1, pages.length), headingOf(page)].filter(Boolean).join(" · "),
            }))}
            onChange={(event) => setChosen(Number(event.target.value))}
          />
          <Button label={t("paging.previous")} icon={<ChevronLeft />} disabled={now === 0} onClick={() => setChosen(now - 1)} />
          <Button label={t("paging.next")} icon={<ChevronRight />} disabled={now === pages.length - 1} onClick={() => setChosen(now + 1)} />
        </nav>
      )}
      {/* a new page of the text is a new box, which starts at its top */}
      <TextBox key={now} label={label}>
        {/* a first heading of a page stands at its top without its own margin */}
        <Markdown text={pages[now]} under={1} className="[&>:first-child]:mt-0" />
      </TextBox>
    </div>
  );
}
