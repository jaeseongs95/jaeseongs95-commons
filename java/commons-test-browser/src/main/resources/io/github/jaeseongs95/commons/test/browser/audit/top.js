// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// Whether the popup on top is the one that the press of args.depth opened.
function top(args) {
  return overlays(args.rules).at(-1)?.dataset.depth === String(args.depth);
}
