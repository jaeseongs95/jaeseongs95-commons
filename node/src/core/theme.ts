// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// The theme a person chose, kept in the storage of the browser; "system" is kept as nothing.
import { useSyncExternalStore } from "react";

export type Theme = "system" | "light" | "dark";

export interface ThemeStore {
  /** While the choice is the one of the system, a change of the system changes the page too; returns the way to stop. */
  followSystemTheme: () => () => void;
  /** Keeps the choice and shows it. */
  setTheme: (theme: Theme) => void;
  /** The chosen theme. */
  useTheme: () => Theme;
}

const DARK = "(prefers-color-scheme: dark)";

function apply(theme: Theme) {
  const dark = theme === "dark" || (theme === "system" && matchMedia(DARK).matches);
  document.documentElement.dataset.theme = dark ? "dark" : "light";
}

/** The theme kept under `storageKey`, which the script before the first paint reads too. One store is made for a key. */
export function themeStore(storageKey: string): ThemeStore {
  const listeners = new Set<() => void>();
  /** The choice that the storage did not take; it holds as long as the page does. */
  let unsaved: Theme | null = null;

  function stored(): Theme {
    if (unsaved !== null) return unsaved;
    try {
      const value = localStorage.getItem(storageKey);
      return value === "light" || value === "dark" ? value : "system";
    } catch (failure) {
      console.error("the chosen theme could not be read", failure); // the storage is blocked
      return "system";
    }
  }

  function subscribe(listener: () => void) {
    listeners.add(listener);
    return () => void listeners.delete(listener);
  }

  return {
    followSystemTheme() {
      const system = matchMedia(DARK);
      const changed = () => {
        if (stored() === "system") apply("system");
      };
      system.addEventListener("change", changed);
      return () => system.removeEventListener("change", changed);
    },
    setTheme(theme) {
      try {
        if (theme === "system") localStorage.removeItem(storageKey);
        else localStorage.setItem(storageKey, theme);
        unsaved = null;
      } catch (failure) {
        console.error("the chosen theme could not be kept", failure); // the choice then lasts as long as the page
        unsaved = theme;
      }
      apply(theme);
      listeners.forEach((listener) => listener());
    },
    useTheme: () => useSyncExternalStore(subscribe, stored),
  };
}
