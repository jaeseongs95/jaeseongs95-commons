// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// The texts of the page that a person cannot read to their end.
function shownCutText(args) {
  return cutText(document.body, document.documentElement.clientWidth, args.settings.hidden);
}
