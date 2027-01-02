// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// A neutral sample application on the frames of the console, opened as `openPage` opens a sample page.
import { usePage } from "@inertiajs/react";
import { FileText, ListChecks, StickyNote } from "lucide-react";
import type { ComponentType, ReactNode } from "react";
import { createKit as desktop } from "../src/console/desktop/kit.js";
import { Finder, type FinderProps } from "../src/console/finder.js";
import { Console, noteWithoutMenu } from "../src/console/frame.js";
import type { Frame, Kit } from "../src/console/kit.js";
import { KitProvider } from "../src/console/kit-provider.js";
import { currentItem, type NavGroup } from "../src/console/nav.js";
import { createKit as phone } from "../src/console/phone/kit.js";
import { deviceActions, useThemeActions } from "../src/console/shared.js";
import { createKit as tablet } from "../src/console/tablet/kit.js";
import type { Device } from "../src/core/types.js";
import { RequestTrouble } from "../src/inertia/trouble.js";
import { Status } from "../src/ui/status.js";
import { openPage, type PageData, type Site } from "./console-app.js";

export const GROUPS: NavGroup[] = [
  {
    key: "daily",
    label: "Daily",
    items: [
      { key: "items", label: "Items", path: "/items", icon: ListChecks },
      { key: "files", label: "Files", path: "/files", icon: FileText, also: ["/attachments/"] },
    ],
  },
  { key: "other", label: "Other", items: [{ key: "notes", label: "Notes", path: "/notes", icon: StickyNote }] },
];

export const FOUND = "sample.found";
export const HIT = { entity: "item", id: "ITEM-2", title: "The second item", state: "OPEN" };

/** What the person did with the account of the frame, since the site was made. */
export interface Told {
  signedOut: number;
  devices: (Device | "auto")[];
}

export const finder = (search: FinderProps["search"], limit = 3) => (
  <Finder
    search={search}
    describe={(hit) =>
      hit.entity === "item"
        ? { key: hit.id, title: hit.title, address: `/items/${hit.id}`, detail: hit.id, status: <Status tone="info">{hit.state}</Status> }
        : null
    }
    pages={GROUPS.flatMap((group) => group.items).map((item) => ({ key: item.key, title: item.label, address: item.path, icon: item.icon }))}
    recent={{ key: FOUND, limit }}
    hint="Type a name"
  />
);

export function sampleFrame(told: Told, over: Partial<Frame> = {}): Frame {
  return {
    brand: { name: "Sample", logo: <svg />, homeHref: "/items" },
    useMenu: () => ({ groups: GROUPS, current: currentItem(GROUPS, usePage().url), hrefOf: (item) => item.path }),
    useSwitch: () => ({
      label: "Space",
      name: "Alpha",
      choices: [
        { label: "Alpha", checked: true, href: "/items" },
        { label: "Beta", href: "/items?space=beta" },
      ],
    }),
    useAccount: () => ({
      themes: useThemeActions(),
      devices: deviceActions(null, (device) => void told.devices.push(device)),
      links: [{ label: "Help", href: "/help", plain: true }],
      signOut: () => void (told.signedOut += 1),
    }),
    useAbout: () => ({ version: "1.2.3", sourceUrl: "https://example.org/source" }),
    finder: finder(async () => ({ items: [HIT], more: false })),
    daily: 1,
    bar: ["items", "files"],
    identifierKeys: ["id"],
    pageRows: 25,
    ...over,
  };
}

const KITS: Record<Device, (frame: Frame) => Kit> = { phone, tablet, desktop };

export interface SampleSite {
  kit: Kit;
  told: Told;
  site: Site;
}

/** The kit of a device with the sample frame, and the site that draws `screens` in it. */
export function sampleSite(device: Device, screens: Record<string, ComponentType>, over: Partial<Frame> = {}): SampleSite {
  const told: Told = { signedOut: 0, devices: [] };
  const kit = KITS[device](sampleFrame(told, over));
  const wrap = ({ children }: { children: ReactNode }) => (
    <KitProvider kit={kit}>
      {children}
      <RequestTrouble />
    </KitProvider>
  );
  return { kit, told, site: { screens, layout: Console, onLoad: noteWithoutMenu, wrap } };
}

export const pageOf = (component: string, url: string, props: Record<string, unknown> = {}): PageData => ({ component, url, props });

/** Opens one screen of the sample site on a device. */
export async function openScreen(
  device: Device,
  screen: ComponentType,
  options: { url?: string; props?: Record<string, unknown>; frame?: Partial<Frame>; screens?: Record<string, ComponentType>; storage?: Record<string, string> } = {},
) {
  const made = sampleSite(device, { screen, ...options.screens }, options.frame);
  const opened = await openPage(pageOf("screen", options.url ?? "/items", options.props), { device, site: made.site, storage: options.storage });
  return { ...opened, ...made };
}
