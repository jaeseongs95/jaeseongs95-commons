// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// The answer to the last save of a form that stays on its page.
import { type ReactNode, useEffect, useRef } from "react";
import { Notice } from "../ui/status.js";
import { useProps } from "./props.js";

/**
 * What the last save of the form inside came to: the focus goes to the text of a save, or to the input that was refused. `saved`
 * is null or undefined while nothing was saved; each answer of the server moves the focus anew.
 */
export function SaveAnswer({ saved, text, children }: { saved: boolean | null | undefined; text: string; children: ReactNode }) {
  const page = useProps();
  const box = useRef<HTMLDivElement>(null);
  useEffect(() => {
    if (typeof saved === "boolean") box.current?.querySelector<HTMLElement>(saved ? '[role="status"]' : '[aria-invalid="true"]')?.focus();
  }, [page, saved]);
  return (
    <div ref={box} className="space-y-4">
      {saved && (
        <Notice tone="good" live focusTarget>
          {text}
        </Notice>
      )}
      {children}
    </div>
  );
}
