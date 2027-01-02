// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
import { router } from "@inertiajs/react";
import { type ReactNode, useState } from "react";
import { t } from "../core/i18n.js";
import { href } from "../core/links.js";
import { confirmWithPasskey } from "../core/passkey.js";
import { ButtonLink } from "../ui/button.js";
import { FooterPlace } from "../ui/dialog-footer.js";
import { Field, Input } from "../ui/field.js";
import { PasskeyButton } from "../ui/passkey.js";
import { Notice } from "../ui/status.js";
import { Form, usePageForm } from "./form.js";
import { useProps, useShell } from "./props.js";
import { guardedSend } from "./send.js";

/** Where the server takes each way of confirming the sign-in once more. */
export interface ReauthPaths {
  /** Takes the field `token` of a form, with the hidden field `returnTo`. */
  token: string;
  passkeyOptions: string;
  passkeyVerify: string;
  /** Leads away to the provider; it is given the parameter `returnTo`. */
  oidc: string;
}

/**
 * The person confirms the sign-in once more before a sensitive action, in the way they signed in (`token`, `passkey` or
 * `oidc`). It counts for one action within five minutes. Show it where the action is, outside of the form of the action.
 */
export function Reauth({ method, fresh, returnTo, paths, asked }: { method: string | null; fresh: boolean; returnTo: string; paths: ReauthPaths; /** The question around it has its own way back. */ asked?: boolean }) {
  const { reauthErrorKey } = useShell();
  const form = usePageForm(paths.token, { token: "" }, { hidden: { returnTo } });
  if (fresh) return <Notice tone="good" title={t("reauth.verifiedBadge")}>{t("reauth.verifiedHelp")}</Notice>;
  return (
    <section aria-label={t("reauth.title")} className="space-y-4 rounded-lg border bg-surface p-5">
      <div className="space-y-1">
        <h2 className="font-semibold">{t("reauth.title")}</h2>
        <p className="text-muted">{t("ui.reauthIntro")}</p>
      </div>
      {reauthErrorKey && (
        <Notice tone="bad" alert>
          {t(reauthErrorKey)}
        </Notice>
      )}
      {/* a step before the action, not the task of a dialog: its button stays with it */}
      {method === "token" && (
        <FooterPlace value={false}>
          <Form form={form} save={t("reauth.token.submit")} extra={asked ? false : undefined} className="max-w-100">
            <Field label={t("reauth.token.label")} error={form.error("token")}>
              {(control) => <Input {...control} {...form.bind("token")} type="password" autoComplete="current-password" required />}
            </Field>
          </Form>
        </FooterPlace>
      )}
      {method === "passkey" && (
        <PasskeyButton
          look="primary"
          className="w-fit"
          run={() => confirmWithPasskey({ options: paths.passkeyOptions, verify: paths.passkeyVerify }, guardedSend({ signingIn: false })).then(() => router.reload())}
        >
          {t("reauth.passkey.button")}
        </PasskeyButton>
      )}
      {method === "oidc" && (
        <ButtonLink look="primary" plain href={href(paths.oidc, { returnTo })}>
          {t("reauth.oidc.button")}
        </ButtonLink>
      )}
    </section>
  );
}

/** What a page with sensitive actions says about the sign-in of the person. */
export interface StepUpState {
  stepUpMethod?: string | null;
  stepUpVerified?: boolean;
  returnTo?: string;
}

/**
 * Shows its content once the person has confirmed the sign-in; until then it asks for it. Put the form of a sensitive action in it. A
 * refusal can use the confirmation up: the form then stays with its input, and the question stands above it again.
 */
export function StepUp({ paths, children, asked }: { paths: ReauthPaths; children?: ReactNode; asked?: boolean }) {
  const { stepUpMethod = null, stepUpVerified = false, returnTo = "/" } = useProps<StepUpState>();
  const [opened, setOpened] = useState(stepUpVerified);
  if (stepUpVerified && !opened) setOpened(true);
  return (
    <div className="space-y-5">
      {!stepUpVerified && <Reauth method={stepUpMethod} fresh={false} returnTo={returnTo} paths={paths} asked={asked} />}
      {opened && children}
    </div>
  );
}
