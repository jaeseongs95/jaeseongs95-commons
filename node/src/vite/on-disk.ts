// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
import { realpathSync } from "node:fs";

/**
 * A path in the case that the disk has, with the drive letter as it was given, as Vite writes its root. An alias that the
 * configuration of Vite builds goes through this: the configuration is read before Vite corrects the case, and from a folder
 * typed in another case the modules under the alias are loaded a second time under another path.
 */
export function onDisk(path: string): string {
  const real = realpathSync.native(path);
  return real[0]?.toLowerCase() === path[0]?.toLowerCase() ? path.slice(0, 1) + real.slice(1) : real;
}
