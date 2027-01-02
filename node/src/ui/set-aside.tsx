// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// A form that waits behind another one in the same dialog.
import { type ReactNode, useContext } from "react";
import { FooterPlace } from "./dialog-footer.js";

/** What is `away` is hidden with what was typed into it, and its actions with it instead of standing at the foot of the dialog. */
export function SetAside({ away, children }: { away: boolean; children: ReactNode }) {
  const place = useContext(FooterPlace);
  return (
    <FooterPlace value={away ? false : place}>
      <div hidden={away}>{children}</div>
    </FooterPlace>
  );
}
