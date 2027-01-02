// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// The number of times that nodes of the topmost popup, or of the content when there is none, are added or taken away in
// args.frames frames without any input: a part that a press has opened stands still.
function stillChanging(args) {
  const top = [...document.querySelectorAll(args.rules.popups)]
      .filter((one) => one.checkVisibility({ visibilityProperty: true }) && !one.hasAttribute("data-ending-style")).at(-1);
  const watched = top ?? document.querySelector(args.rules.content) ?? document.body;
  return new Promise((done) => {
    let changes = 0;
    let left = args.rules.quietFrames;
    const observer = new MutationObserver((records) => { changes += records.length; });
    const frame = () => {
      if (left-- > 0) {
        requestAnimationFrame(frame);
      } else {
        changes += observer.takeRecords().length;
        observer.disconnect();
        done(changes);
      }
    };
    requestAnimationFrame(() => {
      observer.observe(watched, { childList: true, subtree: true });
      frame();
    });
  });
}
