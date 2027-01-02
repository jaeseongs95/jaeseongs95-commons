// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// What the frames of all devices need: the settings of the person, the mark of the product and the messages after a saved form.
import { usePage } from "@inertiajs/react";
import { CircleCheck, Monitor, Moon, Smartphone, Sun, SunMoon, Tablet, TriangleAlert, X } from "lucide-react";
import { type ReactNode, useEffect, useState } from "react";
import { t } from "../core/i18n.js";
import type { Theme } from "../core/theme.js";
import type { Device, Flash as FlashProps } from "../core/types.js";
import { consoleStores } from "../inertia/running.js";
import { Button } from "../ui/button.js";
import { cx } from "../ui/cx.js";
import type { Action } from "../ui/menu.js";

const THEMES: { theme: Theme; icon: typeof Sun }[] = [
  { theme: "system", icon: SunMoon },
  { theme: "light", icon: Sun },
  { theme: "dark", icon: Moon },
];
const DEVICES: { device: Device; icon: typeof Sun }[] = [
  { device: "phone", icon: Smartphone },
  { device: "tablet", icon: Tablet },
  { device: "desktop", icon: Monitor },
];

/** The choices of the theme, of the running console; a hook, for the `themes` of `Frame.useAccount`. */
export function useThemeActions(): Action[] {
  const { theme: store } = consoleStores();
  const theme = store.useTheme();
  return THEMES.map((one) => ({ label: t(`theme.${one.theme}`), icon: <one.icon />, checked: theme === one.theme, onSelect: () => store.setTheme(one.theme) }));
}

/**
 * The choices of the kind of device that the pages are made for, for the `devices` of `Frame.useAccount`. `chosen` is what the
 * person chose, null for the one that the browser tells; `choose` tells the server.
 */
export function deviceActions(chosen: Device | null, choose: (device: Device | "auto") => void): Action[] {
  return [
    { label: t("viewMode.auto"), checked: chosen === null, onSelect: () => choose("auto") },
    ...DEVICES.map((one) => ({
      label: t(`viewMode.${one.device}`),
      icon: <one.icon />,
      checked: chosen === one.device,
      onSelect: () => choose(one.device),
    })),
  ];
}

/** What a saved form says on the next page. It goes by itself; a warning stays until it is closed. */
export function Flash({ className }: { className: string }) {
  const page = usePage();
  const props = page.props as unknown as FlashProps;
  const [closed, setClosed] = useState<unknown>(null);
  const warning = props.flashWarningKey;
  const key = warning ?? props.flashKey;
  useEffect(() => {
    if (!key || warning) return undefined;
    // How long a notice stays before it closes by itself.
    const timer = setTimeout(() => setClosed(page), 6000);
    return () => clearTimeout(timer);
  }, [key, warning, page]);
  const args = (warning ? props.flashWarningArgs : props.flashArgs) ?? [];
  const open = key && closed !== page;
  return (
    <output className={cx("block", className)}>
      {open && (
        <span className="flex items-start gap-3 rounded-md bg-surface py-2 pr-2 pl-4 shadow-pop">
          {warning ? <TriangleAlert aria-hidden="true" className="mt-1.5 size-4 shrink-0 text-warn" /> : <CircleCheck aria-hidden="true" className="mt-1.5 size-4 shrink-0 text-good" />}
          <span className="min-w-0 flex-1 py-1 whitespace-pre-line">
            {props.flashKey && t(props.flashKey, ...(props.flashArgs ?? []))}
            {warning && `${props.flashKey ? "\n" : ""}${t(warning, ...args)}`}
          </span>
          <Button look="ghost" label={t("common.close")} icon={<X />} onClick={() => setClosed(page)} />
        </span>
      )}
    </output>
  );
}

/** The id of the main area of every page, which the skip link goes to. */
export const MAIN_ID = "main";

export const SkipLink = () => (
  // not-sr-only takes the padding away, so the padding and the height are those of the focused link
  <a
    href={`#${MAIN_ID}`}
    className="sr-only z-50 rounded-md bg-surface shadow-pop focus:not-sr-only focus:fixed focus:top-2 focus:left-2 focus:flex focus:min-h-11 focus:items-center focus:px-4 focus:py-2"
  >
    {t("nav.skip")}
  </a>
);

/** The mark of the product in a square of the size that the place gives; the name stands beside it. */
export const Mark = ({ logo, className }: { logo: ReactNode; className: string }) => (
  <span aria-hidden="true" className={cx("grid shrink-0 *:size-full", className)}>
    {logo}
  </span>
);
