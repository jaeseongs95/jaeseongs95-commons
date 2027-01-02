// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
import { router } from "@inertiajs/react";
import { t } from "../core/i18n.js";
import type { Refusal } from "../core/types.js";
import { Button } from "../ui/button.js";
import { Notice } from "../ui/status.js";
import { TextLink } from "../ui/text.js";
import { useProps, useShell } from "./props.js";

// whether the form that was sent last shows its refusal itself; every new request starts without a claim
let claimed = false;

/** Starts without a claim and drops it with every new request; what it returns ends that. */
export function watchRefusal(): () => void {
  claimed = false;
  return router.on("before", ({ detail: { visit } }) => {
    if (!visit.prefetch) claimed = false;
  });
}

/** Called right after a form was sent: it shows a refusal beside its fields, so the page does not. */
export function claimRefusal(): void {
  claimed = true;
}

export const refusalClaimed = (): boolean => claimed;

/** `data-refusal` marks where the focus goes when no input is at fault. */
export function RefusalNotice({ detail, outdated }: { detail: string; outdated?: boolean }) {
  const { reauthSpent } = useShell();
  const { formRefusalLink } = useProps<Refusal>();
  return (
    <div role="alert" tabIndex={-1} data-refusal="" className="outline-none">
      <Notice tone="bad" actions={outdated && <Button onClick={() => location.reload()}>{t("ui.reload")}</Button>}>
        <p>{detail}</p>
        {formRefusalLink && <TextLink href={formRefusalLink}>{t("refusal.unchecked")}</TextLink>}
        {reauthSpent && <p>{t("reauth.spent")}</p>}
      </Notice>
    </div>
  );
}

/** Why an action without a form of its own was refused, such as an item of a menu. Every page has it below its head. */
export function PageRefusal() {
  const { formErrorDetail, formOutdated } = useProps<Refusal>();
  return formErrorDetail && !claimed ? <RefusalNotice detail={formErrorDetail} outdated={formOutdated} /> : null;
}
