// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// The kept pages on the disk of the browser (IndexedDB). Without it, as in some private windows, they live as long as the document.
// Every clearing raises a generation number in the database; a page is written only if that number is still the one from when the
// page was asked for, checked in the same transaction, so that no other tab's clearing is overtaken.

const PAGES = "pages";
const META = "meta";
const GENERATION = "generation";
/** The time of each kept page by its address, beside them, so that the old ones are found without reading the pages. */
const AGES = "ages";

export interface DiskOptions {
  /** The name of the database of the application. */
  database: string;
  /**
   * How many pages are kept: more than the entries that a browser keeps for the way back of one tab (50 in Chromium and
   * Firefox) and the pages that are fetched ahead, together.
   */
  kept: number;
  /** How long a page is kept: the longest life of a sign-in session. */
  maxAgeMs: number;
}

export interface PageDisk {
  /** The number of the last clearing, or null where the disk cannot be used. */
  generation: () => Promise<number | null>;
  clearDisk: () => Promise<void>;
  /** Writes the page unless the disk was cleared since `expected`, the generation from when it was asked for. */
  writeDisk: (url: string, entry: object, expected: Promise<number | null>) => Promise<void>;
  removeFromDisk: (url: string) => Promise<void>;
  /** What is on the disk and still wanted, by address; the rest is deleted. */
  readDisk: <T>(wanted: (entry: T) => boolean) => Promise<[string, T][]>;
  closeDisk: () => void;
}

type Ages = Record<string, number>;

/** Another tab holds the database in an older version and does not let go of it. */
class Blocked extends Error {}

const refused = (error: DOMException | null) => error ?? new Error("the browser refused its database");

const settled = <T>(request: IDBRequest<T>) =>
  new Promise<T>((resolve, reject) => {
    request.onsuccess = () => resolve(request.result);
    request.onerror = () => reject(refused(request.error));
  });

const generationIn = async (meta: IDBObjectStore) => ((await settled(meta.get(GENERATION))) as number | undefined) ?? 0;

const agesIn = async (meta: IDBObjectStore) => ((await settled(meta.get(AGES))) as Ages | undefined) ?? {};

const ageOf = (entry: unknown) => (entry as { at?: number }).at ?? Date.now();

/** The kept pages on the disk. One is made for a database. */
export function pageDisk({ database, kept, maxAgeMs }: DiskOptions): PageDisk {
  if (!Number.isInteger(kept) || kept < 1) throw new RangeError("the number of kept pages is a positive whole number");
  if (!(maxAgeMs > 0)) throw new RangeError("the age of a kept page is a positive number of milliseconds");
  let opened: Promise<IDBDatabase> | null = null;
  /** A clearing failed: what is on the disk may be what should be gone, so it is not used until a clearing succeeds. */
  let distrusted = false;

  function connection(): Promise<IDBDatabase> {
    if (opened) return opened;
    const opening = new Promise<IDBDatabase>((resolve, reject) => {
      const request = indexedDB.open(database, 2);
      let blocked = false;
      const forget = () => {
        if (opened === opening) opened = null;
      };
      request.onupgradeneeded = () => {
        for (const name of [PAGES, META]) if (!request.result.objectStoreNames.contains(name)) request.result.createObjectStore(name);
      };
      // not waited for: the failure stays in `opened`, as another request would only be queued behind this one and never answered
      request.onblocked = () => {
        blocked = true;
        reject(new Blocked("another tab holds the database of the kept pages"));
      };
      request.onsuccess = () => {
        const found = request.result;
        // it came too late for those who asked
        if (blocked) {
          found.close();
          return forget();
        }
        found.onclose = () => (opened = null);
        found.onversionchange = () => {
          found.close();
          opened = null;
        };
        resolve(found);
      };
      request.onerror = () => {
        if (blocked) forget();
        reject(refused(request.error));
      };
    });
    opened = opening;
    return opening;
  }

  /** One transaction over both stores. A connection that broke is opened again and the work is done once more. */
  async function run<T>(mode: IDBTransactionMode, work: (pages: IDBObjectStore, meta: IDBObjectStore) => Promise<T>): Promise<{ value: T } | null> {
    if (typeof indexedDB === "undefined") return null;
    for (let attempt = 1; attempt <= 2; attempt += 1) {
      try {
        const transaction = (await connection()).transaction([PAGES, META], mode);
        const done = new Promise<void>((resolve, reject) => {
          transaction.oncomplete = () => resolve();
          transaction.onabort = () => reject(refused(transaction.error));
        });
        // together: whichever fails first is told, and the other one is not left without a handler
        const [value] = await Promise.all([work(transaction.objectStore(PAGES), transaction.objectStore(META)), done]);
        return { value };
      } catch (failure) {
        if (failure instanceof Blocked) {
          console.error("the pages could not be kept on the disk", failure);
          return null;
        }
        opened = null;
        console.error(attempt === 1 ? "the kept pages are opened again" : "the pages could not be kept on the disk", failure);
      }
    }
    return null;
  }

  async function generation(): Promise<number | null> {
    return (await run("readonly", (_, meta) => generationIn(meta)))?.value ?? null;
  }

  async function clearDisk(): Promise<void> {
    if (typeof indexedDB === "undefined") return;
    const cleared = await run("readwrite", async (pages, meta) => {
      const next = (await generationIn(meta)) + 1;
      await Promise.all([settled(meta.put(next, GENERATION)), settled(meta.delete(AGES)), settled(pages.clear())]);
    });
    distrusted = !cleared;
  }

  async function writeDisk(url: string, entry: object, expected: Promise<number | null>): Promise<void> {
    const asked = await expected;
    if (asked === null || distrusted) return;
    await run("readwrite", async (pages, meta) => {
      if ((await generationIn(meta)) !== asked) return;
      const ages = await agesIn(meta);
      ages[url] = ageOf(entry);
      // other tabs write here too, so the count and the age are held in the transaction of the write
      const oldest = Object.entries(ages).toSorted(([, one], [, other]) => one - other);
      const over = oldest.length - kept;
      const gone = oldest.filter(([, at], index) => index < over || Date.now() - at >= maxAgeMs).map(([key]) => key);
      const put = settled(pages.put(entry, url));
      for (const key of gone) delete ages[key];
      await Promise.all([put, ...gone.map((key) => settled(pages.delete(key))), settled(meta.put(ages, AGES))]);
    });
  }

  async function removeFromDisk(url: string): Promise<void> {
    await run("readwrite", async (pages, meta) => {
      const ages = await agesIn(meta);
      delete ages[url];
      await Promise.all([settled(pages.delete(url)), settled(meta.put(ages, AGES))]);
    });
  }

  async function readDisk<T>(wanted: (entry: T) => boolean): Promise<[string, T][]> {
    if (distrusted) return [];
    const found = await run("readwrite", async (pages, meta) => {
      const [keys, entries] = await Promise.all([settled(pages.getAllKeys()), settled(pages.getAll() as IDBRequest<T[]>)]);
      const live: [string, T][] = [];
      const gone: Promise<unknown>[] = [];
      entries.forEach((entry, index) => {
        const url = String(keys[index]);
        if (wanted(entry)) live.push([url, entry]);
        else gone.push(settled(pages.delete(url)));
      });
      gone.push(settled(meta.put(Object.fromEntries(live.map(([url, entry]) => [url, ageOf(entry)])), AGES)));
      await Promise.all(gone);
      return live;
    });
    return found?.value ?? [];
  }

  function closeDisk(): void {
    void opened?.then((found) => found.close()).catch((failure) => console.error("the kept pages were not open", failure));
    opened = null;
    distrusted = false;
  }

  return { generation, clearDisk, writeDisk, removeFromDisk, readDisk, closeDisk };
}
