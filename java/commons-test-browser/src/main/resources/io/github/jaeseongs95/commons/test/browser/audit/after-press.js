// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// What the last press led to, once the page has been watched for the frames in which nothing may change by itself: the path, the
// number of changes, what was opened and the state of the page. On another page than args.path there is only the path.
async function afterPress(args) {
  const changes = await stillChanging(args);
  const path = location.pathname;
  return path === args.path ? { path, changes, outcome: outcome(args), state: await state(args) } : { path };
}
