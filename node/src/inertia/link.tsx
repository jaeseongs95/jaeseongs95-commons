// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// The link of the pages: Inertia's, which also fetches the page ahead of the click. A `UiProvider` takes it as its `link`.
import { Link as InertiaLink, router } from "@inertiajs/react";
import type { MouseEvent, TouchEvent } from "react";
import { mayFetchAhead } from "../core/connection.js";
import type { UiLinkProps } from "../ui/provider.js";
import { current } from "./running.js";

export function Link({ href, onClick, onTouchStart, ...rest }: UiLinkProps) {
  const mayFetch = !current().options.startsSomething(href);
  // a touch screen makes up a pointer over what is touched, so the pointer counts only where there is a real one
  const hover = mayFetch && window.matchMedia("(hover: hover)").matches;
  const touch = (event: TouchEvent<HTMLAnchorElement>) => {
    onTouchStart?.(event);
    if (mayFetch && mayFetchAhead(true)) router.prefetch(href, { preserveState: rest.preserveState ?? false });
  };
  return (
    <InertiaLink
      {...rest}
      href={href}
      prefetch={hover ? "hover" : false}
      onClick={(event) => onClick?.(event as MouseEvent<HTMLAnchorElement>)}
      onTouchStart={touch}
    />
  );
}
