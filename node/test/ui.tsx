// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// Draws a part of a screen as an application without a router of its own does.
import { render } from "@testing-library/react";
import type { ReactNode } from "react";
import { rowStore } from "../src/core/rows.js";
import { type UiLinkProps, UiProvider } from "../src/ui/provider.js";

function Anchor({ href, preserveState: _state, preserveScroll: _scroll, children, ...rest }: UiLinkProps) {
  return (
    <a {...rest} href={href}>
      {children}
    </a>
  );
}

const rows = rowStore("test.rows", { cookie: "TEST_ROWS", sizes: [10, 25, 50] });

const Wrapper = ({ children }: { children: ReactNode }) => (
  <UiProvider link={Anchor} touch={false} sheet={false} rows={rows}>
    {children}
  </UiProvider>
);

export const show = (node: ReactNode) => render(node, { wrapper: Wrapper });
