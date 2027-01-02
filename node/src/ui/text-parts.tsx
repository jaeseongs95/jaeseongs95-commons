// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// The long texts of a record and what happened to it.
import type { ReactNode } from "react";
import { Markdown } from "./markdown.js";
import { Section } from "./layout.js";
import { TextBox } from "./more.js";
import { Parts } from "./parts.js";
import { Time } from "./text.js";

/** A named long text, for {@link TextParts}: it has a tab to itself and is read in a box of most of the screen. */
export const textPart = (title: string, text: string | null | undefined): { title: string; content: ReactNode } => ({
  title,
  content: (
    <TextBox label={title}>
      <Markdown text={text} />
    </TextBox>
  ),
});

/** The long texts of a record, one at a time: under each other they made the page several screens long. */
export function TextParts({ parts: given }: { parts: ({ title: string; content: ReactNode } | false)[] }) {
  const parts = given.filter((part) => !!part);
  return (
    <Parts
      inside
      parts={parts.map(({ title, content }) => ({
        key: title,
        title,
        content: (
          // with several, the tab above already shows the name
          <Section title={title} quiet={parts.length > 1}>
            {content}
          </Section>
        ),
      }))}
    />
  );
}

export interface Change {
  id: string | number;
  /** What was done. */
  title: string;
  /** By whom. */
  who: ReactNode;
  at: string;
  reason?: string | null;
}

/** What happened, one after another along a line, in the order given. */
export function ChangeList({ changes }: { changes: Change[] }) {
  return (
    <ol className="space-y-4 border-l pl-5">
      {changes.map((change) => (
        <li key={change.id} className="relative before:absolute before:top-2 before:-left-[25px] before:size-2 before:rounded-full before:bg-control">
          <p className="flex flex-wrap gap-x-2">
            <span className="font-medium">{change.title}</span>
            <span className="text-muted">
              {change.who} · <Time at={change.at} />
            </span>
          </p>
          {change.reason && <p className="max-w-[80ch] whitespace-pre-line">{change.reason}</p>}
        </li>
      ))}
    </ol>
  );
}
