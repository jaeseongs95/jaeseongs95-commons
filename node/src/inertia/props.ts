// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
import { usePage } from "@inertiajs/react";
import type { BaseProps } from "../core/types.js";
import { current, type Shell } from "./running.js";

/** The properties of the page on the screen. */
export function useProps<T extends object = object>(): BaseProps & T {
  return usePage().props as unknown as BaseProps & T;
}

/** What the server tells every page. */
export const useShell = (): Shell => current().options.shell(useProps());
