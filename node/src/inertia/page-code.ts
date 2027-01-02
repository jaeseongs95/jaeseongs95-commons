// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// The code of the pages: each one is loaded when it is first shown. The application gives its pages and the frame around them.
import type { ComponentType, ReactNode } from "react";
import { tellTrouble } from "../core/trouble.js";
import type { Device } from "../core/types.js";
import { current, type PageCode } from "./running.js";

/**
 * A page may bring its own frame (`layout`), as a sign-in does; the others get the frame of the console. A page of the
 * console that some of its props show without the menu says so with `withoutMenu`.
 */
export type Page = ComponentType & { layout?: ComponentType<{ children: ReactNode }>; withoutMenu?: (props: Record<string, unknown>) => boolean };
export type PageModule = { default: Page };
/** What `import.meta.glob` of the pages gives: a path that ends in `<folder>/<name>.tsx`, and what loads it. */
export type Pages = Record<string, () => Promise<PageModule>>;

export interface PageCodeOptions {
  /** The frame of a page that brings none of its own. */
  layout: ComponentType<{ children: ReactNode }>;
  /** Sees each page once its code is here, such as to note which of them are shown without the menu. */
  onLoad?: (name: string, page: Page) => void;
  /** Leaves the document for an address. */
  go?: (address: string) => void;
}

export interface LoadedPageCode extends PageCode {
  /** The page that a handler of the server names. */
  load: (name: string, device: Device) => Promise<Page>;
  /**
   * Loads the code of a page that is to be shown, as the `resolve` of `createInertiaApp`. After a new build the old files are
   * gone: the whole document is then loaded anew at the address of the page, once. Without that, or without a connection, the
   * failure is the caller's. Where nothing can be noted, a document loads itself anew at most once, and never for its first
   * page, which the new document would fail on again.
   */
  open: (name: string, device: Device, address: string) => Promise<Page>;
}

const PLACE = /(?:^|\/)(phone|tablet|desktop|shared)\/(.+)\.tsx$/;

/**
 * The pages by the folder and the name of their files. A page that a device lays out in its own way has a file in the folder
 * of the device; the others are in `shared`. The browser loads only the one it shows.
 */
export function pageCode(pages: Pages, { layout, onLoad, go = (address) => location.assign(address) }: PageCodeOptions): LoadedPageCode {
  const files = new Map<string, () => Promise<PageModule>>();
  for (const [path, load] of Object.entries(pages)) {
    const [, folder, name] = PLACE.exec(path) ?? [];
    if (folder && name) files.set(`${folder}/${name}`, load);
  }
  /** The pages whose code this document has, by device and name. */
  const loaded = new Set<string>();
  /** This document already asked for itself anew. */
  let reloaded = false;

  /** Where the address is noted for which the document was loaded anew, so that a page that never loads does not do it without end. */
  const noteKey = () => `${current().options.storage}.reloaded`;

  /** The address that is noted, or null: also where the browser blocks its storage, which `note` then tells. */
  function noted(): string | null {
    try {
      return sessionStorage.getItem(noteKey());
    } catch (failure) {
      console.error("the note of the reload could not be read", failure);
      return null;
    }
  }

  /** Notes the address, or takes the note away with null. Whether the browser let it. */
  function note(address: string | null): boolean {
    try {
      if (address === null) sessionStorage.removeItem(noteKey());
      else sessionStorage.setItem(noteKey(), address);
      return true;
    } catch (failure) {
      console.error("the note of the reload could not be kept", failure);
      return false;
    }
  }

  async function load(name: string, device: Device): Promise<Page> {
    const file = files.get(`${device}/${name}`) ?? files.get(`shared/${name}`);
    if (!file) throw new Error(`there is no page "${name}" for the device "${device}"`);
    const page = (await file()).default;
    loaded.add(`${device}/${name}`);
    page.layout ??= layout;
    onLoad?.(name, page);
    return page;
  }

  async function open(name: string, device: Device, address: string): Promise<Page> {
    try {
      const page = await load(name, device);
      if (noted() === address) note(null);
      return page;
    } catch (failure) {
      if (!navigator.onLine || reloaded || noted() === address || (!note(address) && loaded.size === 0)) {
        tellTrouble({ key: "navigation.loadFailed", write: false });
        throw failure;
      }
      console.error("the code of the page could not be loaded", failure);
      reloaded = true;
      go(address);
      // nothing is drawn while the browser leaves the document
      return new Promise<never>(() => {});
    }
  }

  return {
    load,
    open,
    isLoaded: (name, device) => loaded.has(`${device}/${name}`),
    names: (device) => [...new Set([...files.keys()].flatMap((key) => (key.startsWith(`${device}/`) || key.startsWith("shared/") ? [key.slice(key.indexOf("/") + 1)] : [])))],
    forget() {
      loaded.clear();
      reloaded = false;
    },
  };
}
