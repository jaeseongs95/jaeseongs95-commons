// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
function listOpeners(args) {
  return openers(args.rules).map(({ key, name, declares, off }) => ({ key, name, declares, off }));
}
