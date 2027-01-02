// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// A long text that shows its first lines, with the way to all of it and a copy of the whole.
import { Check, Copy } from "lucide-react";
import { useState } from "react";
import { t } from "../core/i18n.js";
import { Button } from "./button.js";
import { cx } from "./cx.js";
import { useScrollStop } from "./scrolls.js";
import { useCopy } from "./text.js";
import { TextToggle } from "./more.js";

/** Written out, so that the build of the styles finds each class. */
const CLAMP = { 2: "line-clamp-2", 3: "line-clamp-3", 4: "line-clamp-4", 5: "line-clamp-5", 6: "line-clamp-6" } as const;

export function ClampedText({
  text,
  lines,
  longAfter,
  label,
  copyLabel,
  mono,
  copyShort,
}: {
  text: string;
  /** The lines that a long text shows until it is opened. */
  lines: keyof typeof CLAMP;
  /** A text of more characters than this is long, also one of few lines. */
  longAfter: number;
  /** The name of the text, told to a screen reader. */
  label: string;
  /** The name of the button that copies the text. */
  copyLabel: string;
  /** A text in a fixed width, such as a message of a program. */
  mono?: boolean;
  /** A short text has the button that copies it too. */
  copyShort?: boolean;
}) {
  const [open, setOpen] = useState(false);
  const { state, said, copy } = useCopy();
  // opened, a long text scrolls in a box of its own, so that what is around it stays near; the keyboard scrolls it too
  const { ref, tabIndex } = useScrollStop<HTMLFieldSetElement>();
  const long = text.length > longAfter || text.split("\n").length > lines;
  return (
    <div className="space-y-1">
      <fieldset ref={ref} aria-label={label} tabIndex={tabIndex} className={cx("min-w-0", long && open && (mono ? "max-h-[50dvh] overflow-y-auto" : "max-h-[40dvh] overflow-y-auto"))}>
        <p className={cx("break-words whitespace-pre-wrap", mono && "font-mono text-xs", long && !open && CLAMP[lines])}>{text}</p>
      </fieldset>
      {(long || copyShort) && (
        <div className="flex items-center gap-2">
          {long && (
            <TextToggle open={open} onClick={() => setOpen(!open)}>
              {t(open ? "ui.showLess" : "ui.showAll")}
            </TextToggle>
          )}
          <Button look="ghost" className="ml-auto" icon={state === "copied" ? <Check /> : <Copy />} aria-label={copyLabel} onClick={() => copy(text)}>
            {t("common.copy")}
          </Button>
          {/* the word tells everyone that it worked, not only those who see the sign change */}
          <output className={cx("text-xs whitespace-nowrap empty:hidden", state === "failed" ? "text-bad" : "text-good")}>{said}</output>
        </div>
      )}
    </div>
  );
}
