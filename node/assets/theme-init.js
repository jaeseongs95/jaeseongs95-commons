// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// Runs before the first paint, so a page never flashes in the wrong theme (the theme store changes it afterwards). The build
// plugin themeInit writes the key of the storage in.
(() => {
  let stored = null;
  try {
    stored = localStorage.getItem(__STORAGE_KEY__);
  } catch {
    // a browser that blocks the storage follows the system
  }
  const dark = stored === "dark" || (stored !== "light" && matchMedia("(prefers-color-scheme: dark)").matches);
  document.documentElement.dataset.theme = dark ? "dark" : "light";
})();
