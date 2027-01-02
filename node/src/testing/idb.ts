// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// A small stand-in for IndexedDB, which jsdom does not have.

/** Object stores with these names, in memory. A request ends in a later microtask, and its transaction once none is left. */
export function standIn<Name extends string>(names: readonly Name[]) {
  const stores = Object.fromEntries(names.map((name) => [name, new Map<unknown, unknown>()])) as Record<Name, Map<unknown, unknown>>;
  let broken = 0;
  let held = false;
  let closed = 0;
  const blocked: { onsuccess?: () => void; onblocked?: () => void; result?: unknown }[] = [];
  const database = {
    objectStoreNames: { contains: (name: string) => Object.hasOwn(stores, name) },
    close: () => void (closed += 1),
    transaction() {
      if (broken > 0) {
        broken -= 1;
        throw new Error("the connection is closed");
      }
      const transaction: { oncomplete?: () => void; onabort?: () => void; objectStore: (name: Name) => object } = {
        objectStore: (name) => {
          const store = stores[name];
          return {
            get: (key: unknown) => request(() => store.get(key)),
            put: (value: unknown, key: unknown) => request(() => store.set(key, value)),
            delete: (key: unknown) => request(() => store.delete(key)),
            clear: () => request(() => store.clear()),
            getAll: () => request(() => [...store.values()]),
            getAllKeys: () => request(() => [...store.keys()]),
          };
        },
      };
      setImmediate(() => transaction.oncomplete?.());
      return transaction;
    },
  };
  function request(work: () => unknown) {
    const asked: { onsuccess?: () => void; result?: unknown } = {};
    queueMicrotask(() => {
      asked.result = work();
      asked.onsuccess?.();
    });
    return asked;
  }
  return {
    open: () => {
      if (!held) return request(() => database);
      // another tab holds the older version: the request is told so and stays unanswered
      const asked: (typeof blocked)[number] = {};
      blocked.push(asked);
      queueMicrotask(() => asked.onblocked?.());
      return asked;
    },
    /** From now on another tab holds the database. */
    hold: () => void (held = true),
    /** The other tab lets go: what waited is answered now. */
    release: () => {
      held = false;
      for (const asked of blocked.splice(0)) {
        asked.result = database;
        asked.onsuccess?.();
      }
    },
    /** How many connections were closed. */
    closed: () => closed,
    break: (times: number) => void (broken = times),
    /** What each store holds. */
    stores,
  };
}
