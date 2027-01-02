// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// What is said about a page that is not current: that its check takes long, that it could not be checked, or that the session has
// ended.
import { t } from "../core/i18n.js";
import { usePageState } from "../core/page-state.js";
import { Button } from "../ui/button.js";
import { Notice } from "../ui/status.js";
import { retry } from "./page-visits.js";
import { postOnce } from "./requests.js";
import { current } from "./running.js";

/** Stays as long as the page could not be checked: it cannot be closed. */
export function NotChecked() {
  const { standing, slow, signedIn } = usePageState();
  // it takes no room, so that nothing moves under a pointer or a finger; a screen reader is told beside the pages (ui/trouble)
  if (slow) {
    return (
      <div aria-hidden="true" className="pointer-events-none sticky top-2 z-40 m-0 h-0">
        <p className="mx-auto w-fit max-w-[calc(100%-32px)] rounded-md bg-info-soft px-3 py-1 text-sm text-info shadow-pop">{t("navigation.checking")}</p>
      </div>
    );
  }
  if (standing !== "failed") return null;
  return (
    <div className="p-4">
      <Notice
        tone="warn"
        alert
        actions={
          <>
            <Button look="primary" onClick={retry}>
              {t("navigation.retry")}
            </Button>
            {signedIn && <Button onClick={() => postOnce(current().options.session.signOutPath)}>{t("nav.logout")}</Button>}
          </>
        }
      >
        {t("navigation.failed")}
      </Notice>
    </div>
  );
}

export function SessionExpired() {
  return (
    <div className="mx-auto w-full max-w-100">
      <Notice tone="bad" alert actions={<Button look="primary" onClick={() => location.reload()}>{t("navigation.signInAgain")}</Button>}>
        {t("navigation.expired")}
      </Notice>
    </div>
  );
}
