// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
import type { ReactNode } from "react";
import { Link } from "../inertia/link.js";
import { consoleStores } from "../inertia/running.js";
import { WholePageRows } from "../ui/more.js";
import { UiProvider } from "../ui/provider.js";
import { type Kit, KitContext } from "./kit.js";

/**
 * Gives the pages below it the kit of their device, and the parts of the screen what they take from it: the links of Inertia,
 * the device and the chosen rows of the running console. It stands around the application, after `startConsole`.
 */
export function KitProvider({ kit, children }: { kit: Kit; children: ReactNode }) {
  return (
    <KitContext value={kit}>
      <UiProvider link={Link} touch={kit.touch} sheet={kit.sheet} rows={consoleStores().rows}>
        <WholePageRows value={kit.frame.pageRows}>{children}</WholePageRows>
      </UiProvider>
    </KitContext>
  );
}
