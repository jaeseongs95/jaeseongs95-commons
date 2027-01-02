// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// A value that is shown only once, such as a new secret.
import { type ReactNode, useState } from "react";
import { t } from "../core/i18n.js";
import { Button } from "./button.js";
import { Choice } from "./field.js";
import { Facts } from "./layout.js";
import { Notice } from "./status.js";

// one function for all renders, so the notice takes the focus only when it appears
const appeared = (element: HTMLDivElement | null) => element?.focus({ preventScroll: true });

/**
 * It stays until the person closes it, and with `savedLabel` only after they have said that they stored the value. Give it a `key`
 * of the value, so that the next one starts unchecked.
 */
export function SavedSecret({
  title,
  facts,
  warning,
  savedLabel,
  onClose,
  focus,
}: {
  title: string;
  /** Names and values of what was made, the secret among them. */
  facts: ([string, ReactNode] | false | null | undefined)[];
  /** What to do with it before it is gone. */
  warning?: string;
  /** The box that the person checks once the value is stored; without it, there is nothing that could be lost. */
  savedLabel?: string;
  onClose: () => void;
  /** It takes the focus as it appears, and gives it to the content with the id "main" as it is closed. */
  focus?: boolean;
}) {
  const [saved, setSaved] = useState(false);
  const close = () => {
    onClose();
    if (focus) document.getElementById("main")?.focus({ preventScroll: true });
  };
  return (
    <div ref={focus ? appeared : undefined} tabIndex={focus ? -1 : undefined}>
      <Notice tone="warn" alert title={title}>
        <div className="space-y-3 pt-1">
          <Facts items={facts} />
          {warning && <p className="font-medium">{warning}</p>}
          <div className="flex flex-wrap items-center gap-4">
            {savedLabel && <Choice label={savedLabel} checked={saved} onChange={(event) => setSaved(event.target.checked)} />}
            <Button onClick={close} disabled={!!savedLabel && !saved}>
              {t("common.close")}
            </Button>
          </div>
        </div>
      </Notice>
    </div>
  );
}
