// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// Chooses the tab that was chosen before the press of args.depth, or shuts the fold that it opened.
function back(args) {
  const back = document.querySelector("[data-walk-back='" + args.depth + "']")
      ?? document.querySelector("[data-walk='" + args.depth + "'][aria-expanded=true]");
  back?.click();
  return true;
}
