// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// Short phrases side by side, such as the parts of a sum.
import { cx } from "./cx.js";

export interface Phrase {
  text: string;
  /** The classes of a dot before the phrase, such as the color of the part of a bar that it is about. */
  dot?: string;
}

/** Phrases side by side; one that does not fit beside the others goes to the next line, and only one longer than a line breaks. */
export function Phrases({ phrases, className }: { phrases: (Phrase | false)[]; className?: string }) {
  const shown = phrases.filter((phrase) => phrase !== false);
  if (shown.length === 0) return null;
  return (
    // each phrase has the room of its dot before it, and that room of the first one of a line is cut off: no line ends or
    // starts with a dot
    <span className={cx("block overflow-hidden", className)}>
      <span className="-ml-3 flex flex-wrap tabular-nums">
        {shown.map(({ text, dot }, index) => (
          <span key={text} className="relative min-w-0 pl-3">
            {index > 0 && (
              <span aria-hidden="true" className="absolute left-1">
                ·
              </span>
            )}
            {dot && <span aria-hidden="true" className={cx("mr-1 inline-block size-2 rounded-full forced-color-adjust-none", dot)} />}
            {text}
          </span>
        ))}
      </span>
    </span>
  );
}
