// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// What the parts of a screen take from the application around them: how a link goes to a page, and what its device is like.
import { type ComponentPropsWithRef, type ComponentType, createContext, type ReactNode, useContext, useMemo } from "react";
import type { RowStore } from "../core/rows.js";

/**
 * What a part gives a link of the application; a link of an application without a router of its own can ignore the last two.
 * The three events left out never come from a link, and a router gives its own callbacks these names.
 */
export type UiLinkProps = Omit<ComponentPropsWithRef<"a">, "href" | "onCancel" | "onError" | "onProgress"> & {
  href: string;
  /** Another part of the same page: what is not brought anew stays. */
  preserveState?: boolean;
  /** The page keeps its place. */
  preserveScroll?: boolean;
};

export interface Ui {
  /** A link to a page of the application. */
  link: ComponentType<UiLinkProps>;
  /** Fingers use the device: larger targets and 16px inputs. */
  touch: boolean;
  /** Dialogs come from the bottom of the screen. */
  sheet: boolean;
  /** The rows that the person chose for a page of a list. */
  rows: RowStore;
}

const UiContext = createContext<Ui | null>(null);

/** Gives the parts below it what they need; a part that is drawn without it says so. */
export function UiProvider({ link, touch, sheet, rows, children }: Ui & { children: ReactNode }) {
  const ui = useMemo(() => ({ link, touch, sheet, rows }), [link, touch, sheet, rows]);
  return <UiContext value={ui}>{children}</UiContext>;
}

export function useUi(): Ui {
  const ui = useContext(UiContext);
  if (!ui) throw new Error("a part of a screen is shown without a UiProvider");
  return ui;
}

/** The link of the application. */
export function Link(props: UiLinkProps) {
  const { link: Given } = useUi();
  return <Given {...props} />;
}
